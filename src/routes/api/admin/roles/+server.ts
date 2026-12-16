import { json, type RequestHandler } from '@sveltejs/kit';
import { getCustomRoles, createCustomRole } from '$lib/server/db.js';

export const GET: RequestHandler = async ({ locals }) => {
	if (!locals.user || !locals.permissions?.manage_users) {
		return json({ error: 'Forbidden: Manage Users permission required' }, { status: 403 });
	}
	return json({ roles: getCustomRoles() });
};

export const POST: RequestHandler = async ({ request, locals }) => {
	if (!locals.user || !locals.permissions?.manage_users) {
		return json({ error: 'Forbidden: Manage Users permission required' }, { status: 403 });
	}

	let body: any = {};
	try {
		body = await request.json();
	} catch {
		return json({ error: 'Invalid JSON request' }, { status: 400 });
	}

	const result = createCustomRole({
		name: String(body.name || ''),
		description: String(body.description || ''),
		permissions: body.permissions || {}
	});

	if (result.error || !result.role) {
		return json({ error: result.error || 'Failed to create role' }, { status: 400 });
	}

	return json({ success: true, role: result.role }, { status: 201 });
};
