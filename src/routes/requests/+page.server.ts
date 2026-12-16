import { redirect } from '@sveltejs/kit';
import type { PageServerLoad } from './$types.js';
import { getMusicRequests, isRequestsEnabled } from '$lib/server/db.js';

export const load: PageServerLoad = async ({ locals }) => {
	const user = locals.user;
	const canManageRequests = Boolean(locals.permissions?.manage_requests);

	if (!isRequestsEnabled()) {
		throw redirect(303, locals.permissions?.view_vault ? '/' : '/player');
	}

	const requests = getMusicRequests('all');
	return {
		requests,
		isAdmin: canManageRequests,
		currentUserId: user?.id ?? null
	};
};
