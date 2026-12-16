import type { LayoutServerLoad } from './$types.js';
import { getStats, getPendingRequestsCount, isRequestsEnabled } from '$lib/server/db.js';

export const load: LayoutServerLoad = async ({ locals }) => {
	const stats = getStats();
	const requestsEnabled = isRequestsEnabled();
	const pendingRequestsCount = requestsEnabled ? getPendingRequestsCount() : 0;
	return {
		stats,
		requestsEnabled,
		pendingRequestsCount,
		user: locals.user || null,
		authDisabled: locals.authDisabled || false,
		permissions: locals.permissions,
		previewRole: locals.previewRole || null
	};
};
