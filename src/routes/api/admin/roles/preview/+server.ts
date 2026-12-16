import { json, type RequestHandler } from '@sveltejs/kit';
import { getCustomRoleById } from '$lib/server/db.js';
import { isCookieSecure } from '$lib/server/auth.js';

export const PREVIEW_ROLE_COOKIE = 'vault_preview_role';

export const POST: RequestHandler = async ({ request, locals, cookies, url }) => {
	if (!locals.user) {
		return json({ error: 'Unauthorized' }, { status: 401 });
	}

	let body: any = {};
	try {
		body = await request.json();
	} catch {
		return json({ error: 'Invalid JSON request' }, { status: 400 });
	}

	// Exiting preview is always allowed for any logged-in user
	if (body.roleId === null || body.roleId === undefined || body.roleId === '') {
		cookies.delete(PREVIEW_ROLE_COOKIE, { path: '/' });
		return json({ success: true, previewRole: null });
	}

	const realPerms = locals.realPermissions || locals.permissions;
	if (!realPerms?.manage_users) {
		return json({ error: 'Forbidden: Manage Users permission required to preview roles' }, { status: 403 });
	}

	const roleId = parseInt(String(body.roleId), 10);
	if (isNaN(roleId)) {
		return json({ error: 'Invalid role ID' }, { status: 400 });
	}

	const role = getCustomRoleById(roleId);
	if (!role) {
		return json({ error: 'Role not found' }, { status: 404 });
	}

	const realIsOwner = Boolean(locals.authDisabled || locals.user.is_owner === 1);
	if (role.system_key === 'admin' && !realIsOwner) {
		return json({ error: 'Only the server Owner can preview the Admin role' }, { status: 403 });
	}

	cookies.set(PREVIEW_ROLE_COOKIE, String(role.id), {
		path: '/',
		httpOnly: true,
		sameSite: 'lax',
		secure: isCookieSecure(url),
		maxAge: 4 * 60 * 60 // 4 hours
	});

	return json({
		success: true,
		previewRole: {
			id: role.id,
			name: role.name,
			system_key: role.system_key ?? null
		}
	});
};
