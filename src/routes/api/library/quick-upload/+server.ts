import fs from 'node:fs';
import path from 'node:path';
import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import {
	AUDIO_EXTENSIONS,
	getMusicDirectory,
	isPathWithin,
	invalidateScanCache
} from '$lib/server/scanner.js';

const EXTRA_ALLOWED_EXTENSIONS = new Set(['.lrc', '.txt', '.jpg', '.jpeg', '.png', '.webp']);

function sanitizeSegment(str: string, fallback: string): string {
	const cleaned = (str || '')
		.replace(/[/\\?%*:|"<>]/g, '_')
		.replace(/\.+$/g, '')
		.replace(/\s+/g, ' ')
		.trim();
	return cleaned && cleaned !== '.' && cleaned !== '..' ? cleaned : fallback;
}

export const POST: RequestHandler = async ({ request, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	const isAdmin = Boolean(locals.authDisabled || user.role === 'admin');
	if (!isAdmin) return json({ error: 'Admin access required' }, { status: 403 });

	try {
		const formData = await request.formData();
		const files = formData.getAll('files').filter((f): f is File => f instanceof File && Boolean(f.name));
		if (files.length === 0) {
			return json({ error: 'No files provided' }, { status: 400 });
		}

		const musicDir = getMusicDirectory();
		if (!fs.existsSync(musicDir)) fs.mkdirSync(musicDir, { recursive: true });
		const canonicalMusicDir = fs.realpathSync(musicDir);

		const rawTargetFolder = formData.get('targetFolder');
		let destDir: string;
		if (typeof rawTargetFolder === 'string') {
			const cleaned = rawTargetFolder.replace(/\\/g, '/').replace(/^\/+/, '').trim();
			destDir = cleaned ? path.resolve(canonicalMusicDir, cleaned) : canonicalMusicDir;
		} else {
			const artist = sanitizeSegment(String(formData.get('artist') || ''), 'Unknown Artist');
			const album = sanitizeSegment(String(formData.get('album') || ''), 'Uploads');
			const rawYear = String(formData.get('year') || '').trim();
			const year = /^\d{4}$/.test(rawYear) ? rawYear : '';
			const folderStyle = formData.get('folderStyle') === 'album' ? 'album' : 'year_album';
			const albumFolder = folderStyle === 'year_album' && year ? `${year}-${album}` : album;
			destDir = path.resolve(canonicalMusicDir, artist, albumFolder);
		}

		if (destDir !== canonicalMusicDir && !isPathWithin(destDir, canonicalMusicDir)) {
			return json({ error: 'Invalid destination path' }, { status: 403 });
		}

		fs.mkdirSync(destDir, { recursive: true });

		const savedFiles: string[] = [];
		const skippedFiles: string[] = [];

		for (const file of files) {
			const ext = path.extname(file.name).toLowerCase();
			if (!AUDIO_EXTENSIONS.has(ext) && !EXTRA_ALLOWED_EXTENSIONS.has(ext)) {
				skippedFiles.push(file.name);
				continue;
			}
			const cleanName = sanitizeSegment(file.name, `track${ext}`);
			const targetPath = path.join(destDir, cleanName);
			if (!isPathWithin(targetPath, destDir)) continue;
			const buf = Buffer.from(await file.arrayBuffer());
			fs.writeFileSync(targetPath, buf);
			savedFiles.push(cleanName);
		}

		invalidateScanCache();

		return json({
			success: true,
			destRelative: path.relative(canonicalMusicDir, destDir),
			savedCount: savedFiles.length,
			savedFiles,
			skippedFiles
		});
	} catch (err: any) {
		console.error('[QuickUpload] Failed:', err);
		return json({ error: err?.message || 'Upload failed' }, { status: 500 });
	}
};
