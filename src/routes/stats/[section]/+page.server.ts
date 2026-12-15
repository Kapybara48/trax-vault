import { error } from '@sveltejs/kit';
import type { PageServerLoad } from './$types.js';
import { getUserListeningStats, type StatsTimeRange } from '$lib/server/db.js';
import { getAllUsers } from '$lib/server/auth.js';

const VALID_SECTIONS = new Set(['songs', 'artists', 'albums', 'recent']);
const VALID_RANGES = new Set<StatsTimeRange>(['today', '7d', '30d', 'year', 'all']);

export const load: PageServerLoad = async ({ params, url, locals }) => {
	const section = params.section;
	if (!VALID_SECTIONS.has(section)) {
		throw error(404, 'Stats section not found');
	}

	const user = locals.user;
	if (!user) {
		throw error(401, 'Unauthorized');
	}

	const rawRange = (url.searchParams.get('range') || '30d') as StatsTimeRange;
	const range: StatsTimeRange = VALID_RANGES.has(rawRange) ? rawRange : '30d';
	const songQuery = url.searchParams.get('q') || '';
	const requestedScope = url.searchParams.get('scope') || 'me';
	const requestedUserIdRaw = url.searchParams.get('userId');

	const isAdmin = Boolean(locals.authDisabled || user.role === 'admin');
	let targetUserId: number | null = user.id;
	let targetSelection = 'me';

	if (isAdmin) {
		if (requestedUserIdRaw && /^\d+$/.test(requestedUserIdRaw)) {
			targetUserId = Number(requestedUserIdRaw);
			targetSelection = `user:${targetUserId}`;
		} else if (requestedScope === 'all') {
			targetUserId = null;
			targetSelection = 'all';
		}
	}

	const stats = getUserListeningStats(targetUserId, range, songQuery || undefined, 500);
	const users = isAdmin
		? getAllUsers().map((u) => ({ id: u.id, username: u.username, role: u.role }))
		: [];

	return {
		section: section as 'songs' | 'artists' | 'albums' | 'recent',
		range,
		songQuery,
		targetSelection,
		isAdmin,
		users,
		stats
	};
};
