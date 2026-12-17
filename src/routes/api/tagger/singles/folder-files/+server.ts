import path from 'node:path';
import { json, type RequestHandler } from '@sveltejs/kit';
import { scanFolderForTagger } from '$lib/server/tagger.js';

export const GET: RequestHandler = async ({ url, locals }) => {
	if (!locals.user || !locals.permissions?.manage_tagger) {
		return json({ error: 'Forbidden: Tagger permission required' }, { status: 403 });
	}

	const folderPath = (url.searchParams.get('folderPath') || '').trim();
	if (!folderPath) {
		return json({ error: 'Query parameter folderPath is required' }, { status: 400 });
	}

	try {
		const folderData = await scanFolderForTagger(folderPath);
		const files = folderData.tracks.map((t, idx) => ({
			file_path: t.file_path,
			filename: t.file_path ? path.basename(t.file_path) : t.title,
			title: t.title,
			artist: t.artist || folderData.folder_artist || 'Unknown Artist',
			duration_ms: t.duration_ms || null,
			track_number: t.track_number || idx + 1
		}));

		return json({
			folder_path: folderData.folder_path,
			folder_title: folderData.folder_title,
			folder_artist: folderData.folder_artist,
			files
		});
	} catch (err: any) {
		return json({ error: err?.message || 'Failed to scan folder' }, { status: 500 });
	}
};
