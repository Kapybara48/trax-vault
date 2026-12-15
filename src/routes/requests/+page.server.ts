import { redirect } from '@sveltejs/kit';
import type { PageServerLoad } from './$types.js';
import { getMusicRequests, isRequestsEnabled } from '$lib/server/db.js';

export const load: PageServerLoad = async ({ locals }) => {
	const user = locals.user;
	const isAdmin = Boolean(locals.authDisabled || user?.role === 'admin');

	if (!isRequestsEnabled()) {
		throw redirect(303, isAdmin ? '/' : '/player');
	}

	const requests = getMusicRequests('all');
	return {
		requests,
		isAdmin,
		currentUserId: user?.id ?? null
	};
};
