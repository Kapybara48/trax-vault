import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import { db } from '$lib/server/db.js';

const REASON_LABELS: Record<string, string> = {
	out_of_sync: 'Out of Sync / Bad Timing',
	wrong_lyrics: 'Wrong / Inaccurate Lyrics',
	censored: 'Censored Lyrics',
	other: 'Lyrics Issue'
};

export const POST: RequestHandler = async ({ params, request, locals }) => {
	const user = locals.user;
	if (!user) {
		return json({ error: 'Unauthorized' }, { status: 401 });
	}

	const trackId = Number(params.id);
	if (!Number.isFinite(trackId) || trackId <= 0) {
		return json({ error: 'Invalid track ID' }, { status: 400 });
	}

	let body: { reason?: string; note?: string } = {};
	try {
		body = await request.json();
	} catch {
		body = {};
	}

	const reasonKey = typeof body.reason === 'string' && REASON_LABELS[body.reason] ? body.reason : 'out_of_sync';
	const reasonLabel = REASON_LABELS[reasonKey];
	const customNote = typeof body.note === 'string' ? body.note.trim().slice(0, 200) : '';

	const existing = db
		.prepare('SELECT id, notes FROM tracks WHERE id = ?')
		.get(trackId) as { id: number; notes: string | null } | undefined;

	if (!existing) {
		return json({ error: 'Track not found' }, { status: 404 });
	}

	const newLyricsStatus = reasonKey === 'censored' ? 'censored_lrc' : 'unsynced_lrc';
	const flagLine = `[Lyrics Issue: ${reasonLabel}${customNote ? ` — ${customNote}` : ''} (reported by ${user.username})]`;
	const cleanedPrevNotes = (existing.notes || '')
		.split('\n')
		.filter((line) => !line.startsWith('[Lyrics Issue:'))
		.join('\n')
		.trim();
	const combinedNotes = cleanedPrevNotes ? `${flagLine}\n${cleanedPrevNotes}` : flagLine;

	db.prepare(
		`UPDATE tracks
		 SET lyrics = ?,
		     needs_attention = 1,
		     manually_checked = 0,
		     notes = ?,
		     updated_at = datetime('now')
		 WHERE id = ?`
	).run(newLyricsStatus, combinedNotes, trackId);

	return json({
		ok: true,
		trackId,
		lyrics: newLyricsStatus,
		needs_attention: 1,
		notes: combinedNotes
	});
};
