import { json, type RequestHandler } from '@sveltejs/kit';

function extractYouTubeVideoId(rawInput: string): string | null {
	const input = (rawInput || '').trim();
	if (!input) return null;

	// Raw 11-char YouTube ID
	if (/^[a-zA-Z0-9_-]{11}$/.test(input)) {
		return input;
	}

	// Direct img.youtube.com/vi/ID/... or i.ytimg.com/vi/ID/...
	const imgMatch = input.match(/(?:img\.youtube\.com|i\.ytimg\.com)\/vi(?:_webp)?\/([a-zA-Z0-9_-]{11})/i);
	if (imgMatch) return imgMatch[1];

	try {
		const normalized = /^https?:\/\//i.test(input) ? input : `https://${input}`;
		const u = new URL(normalized);
		const host = u.hostname.replace(/^www\./i, '').toLowerCase();

		if (host === 'youtu.be') {
			const id = u.pathname.split('/').filter(Boolean)[0] || '';
			return /^[a-zA-Z0-9_-]{11}$/.test(id) ? id : null;
		}

		if (host.endsWith('youtube.com') || host.endsWith('youtube-nocookie.com')) {
			const vParam = u.searchParams.get('v');
			if (vParam && /^[a-zA-Z0-9_-]{11}$/.test(vParam)) {
				return vParam;
			}
			const parts = u.pathname.split('/').filter(Boolean);
			if (parts.length >= 2 && ['shorts', 'embed', 'live', 'v'].includes(parts[0].toLowerCase())) {
				const id = parts[1];
				return /^[a-zA-Z0-9_-]{11}$/.test(id) ? id : null;
			}
		}
	} catch {}

	return null;
}

export const POST: RequestHandler = async ({ request, locals }) => {
	if (!locals.user) {
		return json({ error: 'Unauthorized' }, { status: 401 });
	}
	if (!(locals.permissions?.view_vault || locals.permissions?.manage_tagger || locals.permissions?.manage_uploads)) {
		return json({ error: 'Forbidden' }, { status: 403 });
	}

	let body: any;
	try {
		body = await request.json();
	} catch {
		return json({ error: 'Invalid JSON body' }, { status: 400 });
	}

	const videoId = extractYouTubeVideoId(String(body?.url || ''));
	if (!videoId) {
		return json({ error: 'Could not extract a valid YouTube video ID from that URL' }, { status: 400 });
	}

	const qualities = ['maxresdefault.jpg', 'sddefault.jpg', 'hqdefault.jpg'];
	let imageBuffer: ArrayBuffer | null = null;
	let usedQuality = '';

	for (const q of qualities) {
		const thumbUrl = `https://img.youtube.com/vi/${videoId}/${q}`;
		try {
			const controller = new AbortController();
			const timer = setTimeout(() => controller.abort(), 8000);
			try {
				const res = await fetch(thumbUrl, {
					signal: controller.signal,
					headers: { Accept: 'image/jpeg,image/*;q=0.8' }
				});
				if (res.ok) {
					const buf = await res.arrayBuffer();
					// YouTube placeholder 404 image is tiny (~1 KB); real thumbnails are much larger
					if (buf.byteLength > 2000) {
						imageBuffer = buf;
						usedQuality = q;
						break;
					}
				}
			} finally {
				clearTimeout(timer);
			}
		} catch {}
	}

	if (!imageBuffer) {
		return json({ error: `Could not fetch thumbnail for YouTube video "${videoId}"` }, { status: 404 });
	}

	return new Response(imageBuffer, {
		status: 200,
		headers: {
			'Content-Type': 'image/jpeg',
			'Content-Length': String(imageBuffer.byteLength),
			'X-YouTube-Video-Id': videoId,
			'X-YouTube-Quality': usedQuality,
			'Cache-Control': 'no-store'
		}
	});
};
