import { json, type RequestHandler } from '@sveltejs/kit';
import { updateCustomRole, deleteCustomRole } from '$lib/server/db.js';

export const PATCH: RequestHandler = async ({ params, request, locals }) => {
	if (!locals.user || !locals.permissions?.manage_users) {
		return json({ error: 'Forbidden: Manage Users permission required' }, { status: 403 });
	}

	const id = parseInt(params.id || '', 10);
	if (isNaN(id)) return json({ error: 'Invalid role ID' }, { status: 400 });

	let body: any = {};
	try {
		body = await request.json();
	} catch {
		return json({ error: 'Invalid JSON request' }, { status: 400 });
	}

	const result = updateCustomRole(id, {
		name: body.name !== undefined ? String(body.name) : undefined,
		description: body.description !== undefined ? String(body.description) : undefined,
		permissions: body.permissions !== undefined ? body.permissions : undefined
	});

	if (result.error || !result.role) {
		return json({ error: result.error || 'Failed to update role' }, { status: 400 });
	}

	return json({ success: true, role: result.role });
};

export const DELETE: RequestHandler = async ({ params, locals }) => {
	if (!locals.user || !locals.permissions?.manage_users) {
		return json({ error: 'Forbidden: Manage Users permission required' }, { status: 403 });
	}

	const id = parseInt(params.id || '', 10);
	if (isNaN(id)) return json({ error: 'Invalid role ID' }, { status: 400 });

	const deleted = deleteCustomRole(id);
	if (!deleted) return json({ error: 'Role not found' }, { status: 404 });

	return json({ success: true });
};
