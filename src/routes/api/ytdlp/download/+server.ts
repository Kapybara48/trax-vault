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

function resolveFolderSegments(
	pattern: string,
	vars: { artist: string; album: string; year: string }
): string[] {
	const raw = (pattern || '{artist}/{year}-{album}').trim();
	return raw
		.split(/[/\\]+/)
		.map((seg) => {
			let s = seg;
			if (!vars.year) {
				// Cleanly collapse empty year delimiters like "{year}-", "{year} - ", "[{year}] ", "({year}) "
				s = s
					.replace(/[\[\(]\s*\{year\}\s*[\]\)]\s*[-_–—]?\s*/gi, '')
					.replace(/\{year\}\s*[-_–—]+\s*/gi, '')
					.replace(/\s*[-_–—]+\s*\{year\}/gi, '')
					.replace(/\{year\}/gi, '');
			}
			s = s
				.replace(/\{artist\}/gi, vars.artist)
				.replace(/\{album\}/gi, vars.album)
				.replace(/\{year\}/gi, vars.year);
			return sanitizeSegment(s, '');
		})
		.filter((seg) => Boolean(seg));
}

function buildYtDlpOutputPattern(
	pattern: string,
	mode: 'single' | 'playlist',
	vars: { artist: string; album: string; year: string }
): string {
	let p = (pattern || (mode === 'playlist' ? '{index} - {title}' : '{title}')).trim();
	// Strip path separators so filename template stays strictly inside destDir
	p = p.replace(/[/\\]+/g, ' ').replace(/\.flac$/i, '').trim();
	if (!p) p = '{title}';

	if (mode === 'single') {
		p = p
			.replace(/\{index\}\s*[-._–—]*\s*/gi, '')
			.trim();
		if (!p) p = '{title}';
	}

	// Escape any literal % before substituting yt-dlp tokens
	p = p.replace(/%/g, '%%');

	const replaced = p
		.replace(/\{index\}/gi, '%(playlist_index)02d')
		.replace(/\{title\}/gi, '%(title)s')
		.replace(/\{artist\}/gi, vars.artist)
		.replace(/\{album\}/gi, vars.album)
		.replace(/\{year\}/gi, vars.year);

	return `${replaced}.%(ext)s`;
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

	const mode: 'single' | 'playlist' = body?.mode === 'playlist' ? 'playlist' : 'single';
	const filePattern =
		typeof body?.filePattern === 'string' && body.filePattern.trim()
			? body.filePattern.trim()
			: '{index} - {title}';

	const musicDir = getMusicDirectory();
	let canonicalMusicDir: string;
	try {
		if (!fs.existsSync(musicDir)) fs.mkdirSync(musicDir, { recursive: true });
		canonicalMusicDir = fs.realpathSync(musicDir);
	} catch (err: any) {
		return json({ error: `Cannot access music directory: ${err?.message}` }, { status: 500 });
	}

	let destDir: string;
	if (typeof body?.targetFolder === 'string') {
		const cleaned = body.targetFolder.replace(/\\/g, '/').replace(/^\/+/, '').trim();
		destDir = cleaned ? path.resolve(canonicalMusicDir, cleaned) : canonicalMusicDir;
	} else {
		const artist = sanitizeSegment(String(body?.artist || ''), 'Unknown Artist');
		const album = sanitizeSegment(String(body?.album || ''), 'Singles');
		const rawYear = String(body?.year || '').trim();
		const year = /^\d{4}$/.test(rawYear) ? rawYear : '';
		const folderPattern =
			typeof body?.folderPattern === 'string' && body.folderPattern.trim()
				? body.folderPattern.trim()
				: '{artist}/{year}-{album}';
		const folderSegments = resolveFolderSegments(folderPattern, { artist, album, year });
		if (folderSegments.length === 0) {
			folderSegments.push(artist, year ? `${year}-${album}` : album);
		}
		destDir = path.resolve(canonicalMusicDir, ...folderSegments);
	}

	if (destDir !== canonicalMusicDir && !isPathWithin(destDir, canonicalMusicDir)) {
		return json({ error: 'Invalid destination path' }, { status: 403 });
	}

	try {
		fs.mkdirSync(destDir, { recursive: true });
	} catch (err: any) {
		return json({ error: `Failed to create folder: ${err?.message}` }, { status: 500 });
	}

	const outputPattern = buildYtDlpOutputPattern(filePattern, mode, {
		artist: '%(artist,uploader)s',
		album: '%(album)s',
		year: '%(release_year)s'
	});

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
		'--newline',
		'--no-colors',
		...(ffmpegPath ? ['--ffmpeg-location', ffmpegPath] : []),
		...(mode === 'playlist' ? ['--yes-playlist', '--ignore-errors'] : ['--no-playlist']),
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
				try {
					invalidateScanCache();
				} catch {}
				if (code === 0) {
					send('done', {
						success: true,
						destRelative: path.relative(canonicalMusicDir, destDir)
					});
				} else {
					send('error', {
						error: `yt-dlp exited with code ${code}. Already downloaded tracks are saved — click Resume to continue where it left off.`
					});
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
