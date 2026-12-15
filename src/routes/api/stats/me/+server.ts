import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import {
	getUserListeningStats,
	getUserTrackListeningMap,
	type StatsTimeRange
} from '$lib/server/db.js';
import { getAllUsers } from '$lib/server/auth.js';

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
	const requestedUserIdRaw = url.searchParams.get('userId');
	const limitRaw = url.searchParams.get('limit');
	const limit = limitRaw ? Number(limitRaw) : undefined;
	const includeTrackMap = url.searchParams.get('trackMap') === '1';

	// Only admins may view server-wide or other users' stats
	const isAdmin = Boolean(locals.authDisabled || user.role === 'admin');
	let targetUserId: number | null = user.id;
	if (isAdmin) {
		if (requestedUserIdRaw && /^\d+$/.test(requestedUserIdRaw)) {
			targetUserId = Number(requestedUserIdRaw);
		} else if (requestedScope === 'all') {
			targetUserId = null;
		}
	}

	try {
		const stats = getUserListeningStats(
			targetUserId,
			range,
			songQuery,
			Number.isFinite(limit) && (limit as number) > 0 ? limit : undefined
		);
		const trackMap = includeTrackMap ? getUserTrackListeningMap(user.id) : undefined;
		const users = isAdmin
			? getAllUsers().map((u) => ({ id: u.id, username: u.username, role: u.role }))
			: undefined;

		return json({
			...stats,
			selectedUserId: targetUserId,
			...(users ? { users } : {}),
			...(trackMap ? { trackMap } : {})
		});
	} catch (err: any) {
		console.error('[Stats] Failed to compute user stats:', err);
		return json({ error: err?.message || 'Failed to compute stats' }, { status: 500 });
	}
};
