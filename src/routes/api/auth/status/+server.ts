import { json, type RequestHandler } from '@sveltejs/kit';
import { APP_VERSION } from '$lib/version.js';

export const GET: RequestHandler = async ({ locals }) => {
	return json({
		authDisabled: Boolean(locals.authDisabled),
		authenticated: Boolean(locals.user),
		user: locals.user
			? {
					id: locals.user.id,
					username: locals.user.username,
					role: locals.user.role
				}
			: null,
		serverVersion: APP_VERSION
	});
};
