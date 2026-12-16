import { json, type RequestHandler } from '@sveltejs/kit';
import { updateUserRole, adminResetPassword, deleteUser } from '$lib/server/auth.js';

export const PATCH: RequestHandler = async ({ params, request, locals }) => {
	if (!locals.user || !locals.permissions?.manage_users) {
		return json({ error: 'Forbidden: Manage Users permission required' }, { status: 403 });
	}

	const targetId = parseInt(params.id || '', 10);
	if (isNaN(targetId)) {
		return json({ error: 'Invalid user ID' }, { status: 400 });
	}

	let body: any = {};
	try {
		body = await request.json();
	} catch {
		return json({ error: 'Invalid JSON request' }, { status: 400 });
	}

	const requestingIsOwner = Boolean(locals.authDisabled || locals.user.is_owner === 1);

	// 1. Role / Custom Role update
	if (body.role !== undefined || body.customRoleId !== undefined) {
		const newRole = body.role === 'admin' ? 'admin' : 'user';
		const customRoleId =
			newRole === 'user' && body.customRoleId !== undefined && body.customRoleId !== null && body.customRoleId !== ''
				? Number(body.customRoleId)
				: null;
		const roleResult = updateUserRole(
			targetId,
			newRole,
			locals.user.id,
			customRoleId && Number.isInteger(customRoleId) ? customRoleId : null,
			requestingIsOwner
		);
		if (!roleResult.success) {
			return json({ error: roleResult.error }, { status: 400 });
		}
	}

	// 2. Password reset
	if (body.newPassword !== undefined) {
		const pwResult = adminResetPassword(targetId, body.newPassword.toString(), requestingIsOwner);
		if (!pwResult.success) {
			return json({ error: pwResult.error }, { status: 400 });
		}
	}

	return json({ success: true });
};

export const DELETE: RequestHandler = async ({ params, locals }) => {
	if (!locals.user || !locals.permissions?.manage_users) {
		return json({ error: 'Forbidden: Manage Users permission required' }, { status: 403 });
	}

	const targetId = parseInt(params.id || '', 10);
	if (isNaN(targetId)) {
		return json({ error: 'Invalid user ID' }, { status: 400 });
	}

	const requestingIsOwner = Boolean(locals.authDisabled || locals.user.is_owner === 1);
	const result = deleteUser(targetId, locals.user.id, requestingIsOwner);
	if (!result.success) {
		return json({ error: result.error || 'Failed to delete user' }, { status: 400 });
	}

	return json({ success: true });
};
