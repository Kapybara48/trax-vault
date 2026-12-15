import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';

const execFileAsync = promisify(execFile);

function isValidHttpUrl(raw: string): boolean {
	try {
		const u = new URL(raw);
		return u.protocol === 'http:' || u.protocol === 'https:';
	} catch {
		return false;
	}
}

export const POST: RequestHandler = async ({ request, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	const isAdmin = Boolean(locals.authDisabled || user.role === 'admin');
	if (!isAdmin) return json({ error: 'Admin access required' }, { status: 403 });

	try {
		const body = await request.json();
		const url = String(body?.url || '').trim();
		if (!url || !isValidHttpUrl(url)) {
			return json({ error: 'Please enter a valid http(s) URL.' }, { status: 400 });
		}

		// Check if URL has a list= parameter (e.g. YouTube watch?v=...&list=...)
		let hasListParam = false;
		try {
			const parsed = new URL(url);
			hasListParam = parsed.searchParams.has('list') || /\/playlist|\/sets\/|\/album\//i.test(parsed.pathname);
		} catch {}

		const { stdout } = await execFileAsync(
			'yt-dlp',
			['--dump-single-json', '--flat-playlist', '--no-warnings', '--socket-timeout', '15', url],
			{ timeout: 30000, maxBuffer: 25 * 1024 * 1024 }
		);

		const info = JSON.parse(stdout);
		const entries = Array.isArray(info.entries) ? info.entries : [];
		const isPlaylist = info._type === 'playlist' || entries.length > 1 || hasListParam;

		const rawYear =
			info.release_year ||
			(typeof info.upload_date === 'string' && /^\d{4}/.test(info.upload_date)
				? Number(info.upload_date.slice(0, 4))
				: null);

		const suggestedArtist =
			info.artist || info.album_artist || info.uploader || info.channel || entries[0]?.uploader || '';
		const suggestedAlbum =
			info.album || (isPlaylist ? info.title || '' : info.title || '');

		return json({
			isPlaylist,
			hasListParam,
			title: info.title || '',
			artist: String(suggestedArtist).replace(/\s*-\s*Topic$/i, '').trim(),
			album: String(suggestedAlbum).trim(),
			year: rawYear || '',
			entryCount: isPlaylist ? entries.length || 1 : 1,
			entries: entries.slice(0, 25).map((e: any) => ({
				title: e.title || e.id || 'Track',
				duration: e.duration || null
			}))
		});
	} catch (err: any) {
		const msg = err?.stderr || err?.message || 'Failed to inspect URL';
		if (/ENOENT/i.test(msg)) {
			return json(
				{ error: 'yt-dlp is not installed on the server. Rebuild Docker image or install yt-dlp + ffmpeg.' },
				{ status: 500 }
			);
		}
		return json({ error: String(msg).slice(0, 400) }, { status: 400 });
	}
};
