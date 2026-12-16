import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import {
	deleteMusicRequest,
	getMusicRequestById,
	getPendingRequestsCount,
	isRequestsEnabled,
	updateMusicRequest,
	type MusicRequestStatus
} from '$lib/server/db.js';

const VALID_STATUSES = new Set<MusicRequestStatus>(['pending', 'approved', 'completed', 'rejected']);

export const PATCH: RequestHandler = async ({ params, request, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	if (!isRequestsEnabled()) {
		return json({ error: 'Music requests are currently disabled.' }, { status: 403 });
	}

	const canManageRequests = Boolean(locals.permissions?.manage_requests);
	if (!canManageRequests) {
		return json({ error: 'Manage Requests permission required' }, { status: 403 });
	}

	const id = Number(params.id);
	if (!Number.isInteger(id) || id <= 0) {
		return json({ error: 'Invalid request ID' }, { status: 400 });
	}

	try {
		const body = await request.json();
		const status = body?.status as MusicRequestStatus | undefined;
		if (status !== undefined && !VALID_STATUSES.has(status)) {
			return json({ error: 'Invalid status value' }, { status: 400 });
		}
		const adminNote =
			body?.admin_note !== undefined ? String(body.admin_note || '').trim() || null : undefined;

		const updated = updateMusicRequest(id, { status, adminNote });
		if (!updated) return json({ error: 'Request not found' }, { status: 404 });

		return json({ request: updated, pendingCount: getPendingRequestsCount() });
	} catch (err: any) {
		return json({ error: err?.message || 'Failed to update request' }, { status: 500 });
	}
};

export const DELETE: RequestHandler = async ({ params, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	if (!isRequestsEnabled()) {
		return json({ error: 'Music requests are currently disabled.' }, { status: 403 });
	}

	const id = Number(params.id);
	if (!Number.isInteger(id) || id <= 0) {
		return json({ error: 'Invalid request ID' }, { status: 400 });
	}

	const existing = getMusicRequestById(id);
	if (!existing) return json({ error: 'Request not found' }, { status: 404 });

	const canManageRequests = Boolean(locals.permissions?.manage_requests);
	if (!canManageRequests) {
		// Regular users can only delete their own pending requests
		if (existing.user_id !== user.id || existing.status !== 'pending') {
			return json({ error: 'You can only cancel your own pending requests.' }, { status: 403 });
		}
	}

	deleteMusicRequest(id);
	return json({ success: true, pendingCount: getPendingRequestsCount() });
};
