import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import { recordListeningEvent } from '$lib/server/db.js';

export const POST: RequestHandler = async ({ request, locals }) => {
	const user = locals.user;
	if (!user) {
		return json({ error: 'Unauthorized' }, { status: 401 });
	}

	let body: any = null;
	try {
		const rawText = await request.text();
		body = rawText ? JSON.parse(rawText) : null;
	} catch {
		return json({ error: 'Invalid JSON payload' }, { status: 400 });
	}

	if (!body || typeof body !== 'object') {
		return json({ error: 'Missing payload' }, { status: 400 });
	}

	const rawEvents = Array.isArray(body.events) ? body.events : [body];
	let recorded = 0;

	// Limit batch size defensively
	for (const ev of rawEvents.slice(0, 200)) {
		if (!ev || typeof ev !== 'object') continue;
		const trackId = Number(ev.trackId ?? ev.track_id);
		const listenedMs = Number(ev.listenedMs ?? ev.listened_ms ?? 0);
		if (!Number.isFinite(trackId) || trackId <= 0) continue;
		if (!Number.isFinite(listenedMs) || listenedMs < 0) continue;

		const ok = recordListeningEvent({
			userId: user.id,
			trackId: Math.trunc(trackId),
			listenedMs: Math.round(listenedMs),
			countedPlay: Boolean(ev.countedPlay ?? ev.counted_play),
			completed: Boolean(ev.completed),
			skipped: Boolean(ev.skipped),
			source: ev.source === 'android' || ev.source === 'subsonic' ? ev.source : 'web',
			playedAt: typeof ev.playedAt === 'string' ? ev.playedAt : typeof ev.played_at === 'string' ? ev.played_at : null
		});
		if (ok) recorded++;
	}

	return json({ ok: true, recorded });
};
