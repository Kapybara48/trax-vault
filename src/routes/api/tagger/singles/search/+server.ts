import { json, type RequestHandler } from '@sveltejs/kit';
import { searchMusicBrainzSinglesPool } from '$lib/server/musicbrainz.js';

export const GET: RequestHandler = async ({ url, locals }) => {
	if (!locals.user || !locals.permissions?.manage_tagger) {
		return json({ error: 'Forbidden: Tagger permission required' }, { status: 403 });
	}

	const artist = (url.searchParams.get('artist') || '').trim();
	const query = (url.searchParams.get('q') || '').trim();
	const limit = parseInt(url.searchParams.get('limit') || '25', 10) || 25;
	const offset = parseInt(url.searchParams.get('offset') || '0', 10) || 0;
	const singlesOnly = url.searchParams.get('singlesOnly') === 'true';

	if (!artist && !query) {
		return json({ error: 'Provide an artist or song title to search' }, { status: 400 });
	}

	const result = await searchMusicBrainzSinglesPool({
		artist,
		query,
		limit,
		offset,
		singlesOnly
	});

	return json(result);
};
