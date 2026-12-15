import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import {
	isRequestsDisabledByEnv,
	isRequestsEnabled,
	setRequestsEnabled
} from '$lib/server/db.js';

export const POST: RequestHandler = async ({ request, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });

	const isAdmin = Boolean(locals.authDisabled || user.role === 'admin');
	if (!isAdmin) return json({ error: 'Admin access required' }, { status: 403 });

	if (isRequestsDisabledByEnv()) {
		return json(
			{
				error: 'Requests are disabled via the DISABLE_REQUESTS environment variable.',
				enabled: false,
				disabledByEnv: true
			},
			{ status: 400 }
		);
	}

	try {
		const body = await request.json();
		const enabled = Boolean(body?.enabled);
		setRequestsEnabled(enabled);
		return json({ success: true, enabled: isRequestsEnabled(), disabledByEnv: false });
	} catch (err: any) {
		return json({ error: err?.message || 'Failed to update setting' }, { status: 500 });
	}
};
