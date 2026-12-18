import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import { db, starItem, unstarItem, isItemStarred } from '$lib/server/db.js';

function getUserLikedIds(userId: number): { likedTrackIds: number[]; likedAlbumIds: number[] } {
	const rows = db
		.prepare(
			`SELECT item_type, item_id FROM starred_items WHERE user_id = ? AND item_type IN ('track', 'album') ORDER BY created_at DESC, id DESC`
		)
		.all(userId) as Array<{ item_type: string; item_id: number }>;

	const likedTrackIds: number[] = [];
	const likedAlbumIds: number[] = [];
	for (const r of rows) {
		if (r.item_type === 'track') likedTrackIds.push(r.item_id);
		else if (r.item_type === 'album') likedAlbumIds.push(r.item_id);
	}
	return { likedTrackIds, likedAlbumIds };
}

export const GET: RequestHandler = async ({ locals }) => {
	const userId = locals.user?.id || 1;
	try {
		return json(getUserLikedIds(userId));
	} catch (err: any) {
		console.error('Failed to load likes:', err);
		return json({ error: err.message || 'Failed to load likes' }, { status: 500 });
	}
};

export const POST: RequestHandler = async ({ request, locals }) => {
	const userId = locals.user?.id || 1;
	try {
		const body = await request.json();
		const type = body.type === 'album' ? 'album' : body.type === 'track' ? 'track' : null;
		const id = Number(body.id);
		if (!type || !Number.isInteger(id) || id <= 0) {
			return json({ error: 'Valid type ("track" | "album") and positive numeric id are required' }, { status: 400 });
		}

		const currentlyLiked = isItemStarred(userId, type, id);
		const nextLiked = typeof body.liked === 'boolean' ? body.liked : !currentlyLiked;

		if (nextLiked) {
			starItem(userId, type, id);
		} else {
			unstarItem(userId, type, id);
		}

		return json({
			success: true,
			type,
			id,
			liked: nextLiked,
			...getUserLikedIds(userId)
		});
	} catch (err: any) {
		console.error('Failed to toggle like:', err);
		return json({ error: err.message || 'Failed to toggle like' }, { status: 500 });
	}
};

export const DELETE: RequestHandler = async ({ locals }) => {
	const userId = locals.user?.id || 1;
	try {
		db.prepare(`DELETE FROM starred_items WHERE user_id = ? AND item_type IN ('track', 'album')`).run(userId);
		return json({ success: true, likedTrackIds: [], likedAlbumIds: [] });
	} catch (err: any) {
		console.error('Failed to clear likes:', err);
		return json({ error: err.message || 'Failed to clear likes' }, { status: 500 });
	}
};
