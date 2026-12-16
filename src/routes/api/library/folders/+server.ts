import fs from 'node:fs';
import path from 'node:path';
import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import { AUDIO_EXTENSIONS, getMusicDirectory, isPathWithin } from '$lib/server/scanner.js';

function sanitizeFolderName(name: string): string {
	return (name || '')
		.replace(/[/\\?%*:|"<>]/g, '_')
		.replace(/\.+$/g, '')
		.replace(/\s+/g, ' ')
		.trim();
}

function resolveCanonicalMusicDir(): string {
	const musicDir = getMusicDirectory();
	if (!fs.existsSync(musicDir)) {
		fs.mkdirSync(musicDir, { recursive: true });
	}
	return fs.realpathSync(musicDir);
}

function resolveSafeSubdir(canonicalMusicDir: string, relPath: string): string | null {
	const cleaned = (relPath || '').replace(/\\/g, '/').replace(/^\/+/, '').trim();
	const target = cleaned ? path.resolve(canonicalMusicDir, cleaned) : canonicalMusicDir;
	if (target !== canonicalMusicDir && !isPathWithin(target, canonicalMusicDir)) {
		return null;
	}
	return target;
}

export const GET: RequestHandler = async ({ url, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	if (!locals.permissions?.manage_uploads && !locals.permissions?.view_vault) {
		return json({ error: 'Uploads permission required' }, { status: 403 });
	}

	try {
		const canonicalMusicDir = resolveCanonicalMusicDir();
		const relParam = url.searchParams.get('path') || '';
		const targetDir = resolveSafeSubdir(canonicalMusicDir, relParam);

		if (!targetDir || !fs.existsSync(targetDir)) {
			return json({ error: 'Folder not found' }, { status: 404 });
		}

		const entries = fs.readdirSync(targetDir, { withFileTypes: true });
		const folders: Array<{ name: string; path: string }> = [];
		let audioCount = 0;

		for (const entry of entries) {
			if (entry.name.startsWith('.')) continue;
			if (entry.isDirectory()) {
				const childAbs = path.join(targetDir, entry.name);
				const childRel = path.relative(canonicalMusicDir, childAbs).replace(/\\/g, '/');
				folders.push({ name: entry.name, path: childRel });
			} else if (entry.isFile()) {
				const ext = path.extname(entry.name).toLowerCase();
				if (AUDIO_EXTENSIONS.has(ext)) audioCount++;
			}
		}

		folders.sort((a, b) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base', numeric: true }));

		const currentRel =
			targetDir === canonicalMusicDir
				? ''
				: path.relative(canonicalMusicDir, targetDir).replace(/\\/g, '/');

		const parentRel =
			currentRel === ''
				? null
				: currentRel.includes('/')
					? currentRel.slice(0, currentRel.lastIndexOf('/'))
					: '';

		return json({
			currentPath: currentRel,
			parentPath: parentRel,
			folders,
			audioCount
		});
	} catch (err: any) {
		console.error('[LibraryFolders] GET failed:', err);
		return json({ error: err?.message || 'Failed to read folders' }, { status: 500 });
	}
};

export const POST: RequestHandler = async ({ request, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	if (!locals.permissions?.manage_uploads && !locals.permissions?.view_vault) {
		return json({ error: 'Uploads permission required' }, { status: 403 });
	}

	try {
		const body = await request.json();
		const parentPath = String(body?.parentPath || '');
		const rawName = String(body?.name || '');
		const cleanName = sanitizeFolderName(rawName);

		if (!cleanName || cleanName === '.' || cleanName === '..') {
			return json({ error: 'Please enter a valid folder name.' }, { status: 400 });
		}

		const canonicalMusicDir = resolveCanonicalMusicDir();
		const parentAbs = resolveSafeSubdir(canonicalMusicDir, parentPath);
		if (!parentAbs || !fs.existsSync(parentAbs)) {
			return json({ error: 'Parent folder not found' }, { status: 404 });
		}

		const newDirAbs = path.resolve(parentAbs, cleanName);
		if (!isPathWithin(newDirAbs, canonicalMusicDir)) {
			return json({ error: 'Invalid folder path' }, { status: 403 });
		}

		fs.mkdirSync(newDirAbs, { recursive: true });
		const createdPath = path.relative(canonicalMusicDir, newDirAbs).replace(/\\/g, '/');

		return json({ success: true, name: cleanName, path: createdPath });
	} catch (err: any) {
		console.error('[LibraryFolders] POST failed:', err);
		return json({ error: err?.message || 'Failed to create folder' }, { status: 500 });
	}
};
