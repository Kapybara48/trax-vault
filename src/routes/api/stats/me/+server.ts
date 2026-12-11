import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import {
	getUserListeningStats,
	getUserTrackListeningMap,
	type StatsTimeRange
} from '$lib/server/db.js';

const VALID_RANGES = new Set<StatsTimeRange>(['today', '7d', '30d', 'year', 'all']);

export const GET: RequestHandler = async ({ url, locals }) => {
	const user = locals.user;
	if (!user) {
		return json({ error: 'Unauthorized' }, { status: 401 });
	}

	const rawRange = (url.searchParams.get('range') || '30d') as StatsTimeRange;
	const range: StatsTimeRange = VALID_RANGES.has(rawRange) ? rawRange : '30d';
	const songQuery = url.searchParams.get('q') || undefined;
	const requestedScope = url.searchParams.get('scope') || 'me';
	const includeTrackMap = url.searchParams.get('trackMap') === '1';

	// Only admins may view server-wide aggregated stats
	const isAdmin = Boolean(locals.authDisabled || user.role === 'admin');
	const targetUserId = requestedScope === 'all' && isAdmin ? null : user.id;

	try {
		const stats = getUserListeningStats(targetUserId, range, songQuery);
		const trackMap = includeTrackMap ? getUserTrackListeningMap(user.id) : undefined;
		return json({
			...stats,
			...(trackMap ? { trackMap } : {})
		});
	} catch (err: any) {
		console.error('[Stats] Failed to compute user stats:', err);
		return json({ error: err?.message || 'Failed to compute stats' }, { status: 500 });
	}
};
