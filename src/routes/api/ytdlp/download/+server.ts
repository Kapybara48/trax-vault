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

export const POST: RequestHandler = async ({ request, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	const isAdmin = Boolean(locals.authDisabled || user.role === 'admin');
	if (!isAdmin) return json({ error: 'Admin access required' }, { status: 403 });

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

	const mode: 'single' | 'playlist' = body?.mode === 'playlist' ? 'playlist' : 'single';
	const artist = sanitizeSegment(String(body?.artist || ''), 'Unknown Artist');
	const album = sanitizeSegment(String(body?.album || ''), 'Singles');
	const rawYear = String(body?.year || '').trim();
	const year = /^\d{4}$/.test(rawYear) ? rawYear : '';
	const folderStyle: 'year_album' | 'album' = body?.folderStyle === 'album' ? 'album' : 'year_album';
	const fileTemplate: 'index_title' | 'title' = body?.fileTemplate === 'title' ? 'title' : 'index_title';

	const musicDir = getMusicDirectory();
	let canonicalMusicDir: string;
	try {
		if (!fs.existsSync(musicDir)) fs.mkdirSync(musicDir, { recursive: true });
		canonicalMusicDir = fs.realpathSync(musicDir);
	} catch (err: any) {
		return json({ error: `Cannot access music directory: ${err?.message}` }, { status: 500 });
	}

	const albumFolder = folderStyle === 'year_album' && year ? `${year} - ${album}` : album;
	const destDir = path.resolve(canonicalMusicDir, artist, albumFolder);

	if (!isPathWithin(destDir, canonicalMusicDir)) {
		return json({ error: 'Invalid destination path' }, { status: 403 });
	}

	try {
		fs.mkdirSync(destDir, { recursive: true });
	} catch (err: any) {
		return json({ error: `Failed to create folder: ${err?.message}` }, { status: 500 });
	}

	const outputPattern =
		fileTemplate === 'index_title' && mode === 'playlist'
			? '%(playlist_index)02d - %(title)s.%(ext)s'
			: '%(title)s.%(ext)s';

	const ffmpegPath = getFfmpegPath();
	const args = [
		'-x',
		'--audio-format',
		'flac',
		'--audio-quality',
		'0',
		'--embed-metadata',
		'--embed-thumbnail',
		'--add-metadata',
		'--newline',
		'--no-colors',
		...(ffmpegPath ? ['--ffmpeg-location', ffmpegPath] : []),
		mode === 'playlist' ? '--yes-playlist' : '--no-playlist',
		'-o',
		path.join(destDir, outputPattern),
		url
	];

	const encoder = new TextEncoder();

	const stream = new ReadableStream({
		start(controller) {
			const send = (event: string, payload: any) => {
				try {
					controller.enqueue(encoder.encode(`event: ${event}\ndata: ${JSON.stringify(payload)}\n\n`));
				} catch {}
			};

			send('status', {
				message: `Downloading FLAC to ${path.relative(canonicalMusicDir, destDir)}...`,
				destRelative: path.relative(canonicalMusicDir, destDir)
			});

			const child = spawn('yt-dlp', args, { stdio: ['ignore', 'pipe', 'pipe'] });

			const handleChunk = (chunk: Buffer, isError = false) => {
				const lines = chunk.toString('utf8').split(/\r?\n/);
				for (const line of lines) {
					const trimmed = line.trim();
					if (!trimmed) continue;
					send(isError ? 'stderr' : 'log', { line: trimmed });
				}
			};

			child.stdout.on('data', (chunk) => handleChunk(chunk, false));
			child.stderr.on('data', (chunk) => handleChunk(chunk, true));

			child.on('error', (err) => {
				send('error', { error: err.message });
				try {
					controller.close();
				} catch {}
			});

			child.on('close', (code) => {
				if (code === 0) {
					try {
						invalidateScanCache();
					} catch {}
					send('done', {
						success: true,
						destRelative: path.relative(canonicalMusicDir, destDir)
					});
				} else {
					send('error', { error: `yt-dlp exited with code ${code}` });
				}
				try {
					controller.close();
				} catch {}
			});
		}
	});

	return new Response(stream, {
		headers: {
			'Content-Type': 'text/event-stream',
			'Cache-Control': 'no-cache',
			Connection: 'keep-alive'
		}
	});
};
