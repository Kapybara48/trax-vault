import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import {
	createMusicRequest,
	getMusicRequests,
	getPendingRequestsCount,
	isRequestsEnabled,
	type MusicRequestType
} from '$lib/server/db.js';

function isValidOptionalUrl(raw: string): boolean {
	if (!raw) return true;
	try {
		const u = new URL(raw);
		return u.protocol === 'http:' || u.protocol === 'https:';
	} catch {
		return false;
	}
}

export const GET: RequestHandler = async ({ url, locals }) => {
	if (!locals.user) return json({ error: 'Unauthorized' }, { status: 401 });
	if (!isRequestsEnabled()) {
		return json({ error: 'Music requests are currently disabled.' }, { status: 403 });
	}

	const status = url.searchParams.get('status') || 'all';
	const requests = getMusicRequests(status);
	const pendingCount = getPendingRequestsCount();
	return json({ requests, pendingCount });
};

export const POST: RequestHandler = async ({ request, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	if (!isRequestsEnabled()) {
		return json({ error: 'Music requests are currently disabled.' }, { status: 403 });
	}

	try {
		const body = await request.json();
		const title = String(body?.title || '').trim();
		const artist = String(body?.artist || '').trim();
		const rawUrl = String(body?.url || '').trim();
		const notes = String(body?.notes || '').trim();
		const requestType: MusicRequestType = body?.request_type === 'album' ? 'album' : 'song';

		if (!title && !artist && !rawUrl && !notes) {
			return json({ error: 'Please fill in at least one field (title, artist, URL, or notes).' }, { status: 400 });
		}
		if (title.length > 200 || artist.length > 200 || notes.length > 500 || rawUrl.length > 1000) {
			return json({ error: 'Input exceeds maximum allowed length.' }, { status: 400 });
		}
		if (rawUrl && !isValidOptionalUrl(rawUrl)) {
			return json({ error: 'Reference URL must start with http:// or https://' }, { status: 400 });
		}

		const created = createMusicRequest({
			userId: user.id,
			username: user.username,
			requestType,
			title,
			artist,
			url: rawUrl || null,
			notes: notes || null
		});

		return json({ request: created, pendingCount: getPendingRequestsCount() }, { status: 201 });
	} catch (err: any) {
		console.error('[Requests] Create failed:', err);
		return json({ error: err?.message || 'Failed to submit request' }, { status: 500 });
	}
};
