import { json, type RequestHandler } from '@sveltejs/kit';
import { lookupMusicBrainzByUrlOrId } from '$lib/server/musicbrainz.js';

export const GET: RequestHandler = async ({ url, locals }) => {
	if (!locals.user || !locals.permissions?.manage_tagger) {
		return json({ error: 'Forbidden: Tagger permission required' }, { status: 403 });
	}

	const input = (url.searchParams.get('input') || '').trim();
	if (!input) {
		return json({ error: 'Provide a MusicBrainz URL or UUID' }, { status: 400 });
	}

	const result = await lookupMusicBrainzByUrlOrId(input);
	if (result.error && result.recordings.length === 0) {
		return json({ error: result.error, recordings: [] }, { status: 404 });
	}

	return json(result);
};
