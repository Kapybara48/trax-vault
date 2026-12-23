import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import { getMusicDirectory, isPathWithin, invalidateScanCache } from '$lib/server/scanner.js';
import { getFfmpegPath } from '$lib/server/transcoder.js';

function isValidHttpUrl(raw: string): boolean {
	try {
		const u = new URL(raw);
		return u.protocol === 'http:' || u.protocol === 'https:';
	} catch {
		return false;
	}
}

function sanitizeSegment(str: string, fallback: string): string {
	const cleaned = (str || '')
		.replace(/[/\\?%*:|"<>]/g, '_')
		.replace(/\.+$/g, '')
		.replace(/\s+/g, ' ')
		.trim();
	return cleaned && cleaned !== '.' && cleaned !== '..' ? cleaned : fallback;
}

function cleanArtistName(raw: string): string {
	return (raw || '')
		.replace(/\s*-\s*Topic$/i, '')
		.replace(/\s*VEVO$/i, '')
		.trim();
}

function runCommandCollect(cmd: string, args: string[], timeoutMs = 45000): Promise<{ code: number; stdout: string; stderr: string }> {
	return new Promise((resolve) => {
		const child = spawn(cmd, args, { stdio: ['ignore', 'pipe', 'pipe'] });
		let stdout = '';
		let stderr = '';
		let finished = false;

		const timer = setTimeout(() => {
			if (!finished) {
				finished = true;
				try {
					child.kill('SIGTERM');
				} catch {}
				resolve({ code: -1, stdout, stderr: stderr || 'Timed out' });
			}
		}, timeoutMs);

		child.stdout.on('data', (c) => (stdout += c.toString('utf8')));
		child.stderr.on('data', (c) => (stderr += c.toString('utf8')));
		child.on('error', (err) => {
			if (!finished) {
				finished = true;
				clearTimeout(timer);
				resolve({ code: -1, stdout, stderr: err.message });
			}
		});
		child.on('close', (code) => {
			if (!finished) {
				finished = true;
				clearTimeout(timer);
				resolve({ code: code ?? 1, stdout, stderr });
			}
		});
	});
}

export const POST: RequestHandler = async ({ request, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	if (!locals.permissions?.manage_uploads) return json({ error: 'Uploads permission required' }, { status: 403 });

	let body: any;
	try {
		body = await request.json();
	} catch {
		return json({ error: 'Invalid JSON body' }, { status: 400 });
	}

	const url = String(body?.url || '').trim();
	if (!url || !isValidHttpUrl(url)) {
		return json({ error: 'Invalid URL' }, { status: 400 });
	}

	const artistOverride = typeof body?.artistOverride === 'string' ? body.artistOverride.trim() : '';
	const customTargetFolder = typeof body?.targetFolder === 'string' ? body.targetFolder.trim() : '';

	const musicDir = getMusicDirectory();
	let canonicalMusicDir: string;
	try {
		if (!fs.existsSync(musicDir)) fs.mkdirSync(musicDir, { recursive: true });
		canonicalMusicDir = fs.realpathSync(musicDir);
	} catch (err: any) {
		return json({ error: `Cannot access music directory: ${err?.message}` }, { status: 500 });
	}

	// Probe lightweight metadata to resolve artist/title when routing automatically
	let detectedArtist = artistOverride;
	let detectedTitle = '';
	if (!customTargetFolder) {
		const probe = await runCommandCollect(
			'yt-dlp',
			['--dump-single-json', '--no-playlist', '--no-warnings', '--skip-download', url],
			30000
		);
		if (probe.code === 0 && probe.stdout.trim()) {
			try {
				const meta = JSON.parse(probe.stdout.trim());
				detectedTitle = String(meta.track || meta.title || '').trim();
				if (!detectedArtist) {
					const rawArtist = String(meta.artist || meta.album_artist || meta.creator || meta.uploader || meta.channel || '').trim();
					// If comma-separated artists (e.g. "Artist A, Artist B"), use primary artist for folder
					const primary = rawArtist.split(/[,;&]/)[0]?.trim() || rawArtist;
					detectedArtist = cleanArtistName(primary);
				}
			} catch {}
		}
	}

	let destDir: string;
	if (customTargetFolder) {
		const cleaned = customTargetFolder.replace(/\\/g, '/').replace(/^\/+/, '').trim();
		destDir = cleaned ? path.resolve(canonicalMusicDir, cleaned) : canonicalMusicDir;
	} else {
		const safeArtist = sanitizeSegment(detectedArtist || 'Unknown Artist', 'Unknown Artist');
		destDir = path.resolve(canonicalMusicDir, safeArtist, 'Singles');
	}

	if (destDir !== canonicalMusicDir && !isPathWithin(destDir, canonicalMusicDir)) {
		return json({ error: 'Invalid destination path' }, { status: 403 });
	}

	try {
		fs.mkdirSync(destDir, { recursive: true });
	} catch (err: any) {
		return json({ error: `Failed to create folder: ${err?.message}` }, { status: 500 });
	}

	const ffmpegPath = getFfmpegPath();
	const archivePath = path.join(destDir, '.ytdlp-archive.txt');
	const args = [
		'-f',
		'bestaudio/bestaudio*',
		'-x',
		'--audio-format',
		'flac',
		'--audio-quality',
		'0',
		'--continue',
		'--no-overwrites',
		'--download-archive',
		archivePath,
		'--retries',
		'5',
		'--fragment-retries',
		'5',
		'--embed-metadata',
		'--add-metadata',
		'--postprocessor-args',
		'Metadata:-metadata album=Singles',
		'--no-playlist',
		'--no-colors',
		...(ffmpegPath ? ['--ffmpeg-location', ffmpegPath] : []),
		'-o',
		path.join(destDir, '%(title)s.%(ext)s'),
		url
	];

	const dl = await runCommandCollect('yt-dlp', args, 5 * 60 * 1000);
	if (dl.code !== 0) {
		const errLine =
			dl.stderr
				.split(/\r?\n/)
				.map((l) => l.trim())
				.filter((l) => l.startsWith('ERROR:'))
				.pop() || `yt-dlp exited with code ${dl.code}`;
		return json({ error: errLine }, { status: 500 });
	}

	try {
		invalidateScanCache();
	} catch {}

	return json({
		success: true,
		title: detectedTitle || url,
		artist: detectedArtist || 'Unknown Artist',
		destRelative: path.relative(canonicalMusicDir, destDir)
	});
};
