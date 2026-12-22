import fs from 'node:fs';
import path from 'node:path';
import { error } from '@sveltejs/kit';
import type { PageServerLoad } from './$types.js';
import { db, getAlbumById, getAlbums } from '$lib/server/db.js';
import { getMusicDirectory, resolveTrackFilePath } from '$lib/server/scanner.js';

export const load: PageServerLoad = async ({ params }) => {
	const id = parseInt(params.id, 10);
	if (isNaN(id)) {
		throw error(400, 'Invalid album ID');
	}

	const result = getAlbumById(id);
	if (!result) {
		throw error(404, 'Album not found');
	}

	// Real-time disk presence check to immediately detect moved/renamed folders
	const rawMusicDir = getMusicDirectory();
	let canonicalMusicDir: string;
	try {
		canonicalMusicDir = fs.existsSync(rawMusicDir) ? fs.realpathSync(rawMusicDir) : path.resolve(rawMusicDir);
	} catch {
		canonicalMusicDir = path.resolve(rawMusicDir);
	}

	const folderCounts = new Map<string, number>();
	let missingFileCount = 0;
	const syncMissingStmt = db.prepare(`UPDATE tracks SET is_missing = ? WHERE id = ?`);

	for (const tr of result.tracks) {
		if (!tr.file_path) continue;
		const resolved = resolveTrackFilePath(tr);
		const exists = Boolean(resolved && fs.existsSync(resolved));
		const dirForCount = path.dirname(resolved || tr.file_path);
		const rel = path.relative(canonicalMusicDir, dirForCount).replace(/\\/g, '/');
		if (rel && rel !== '.' && !rel.startsWith('..')) {
			folderCounts.set(rel, (folderCounts.get(rel) || 0) + 1);
		}
		if (!exists) {
			missingFileCount++;
			if (tr.is_missing !== 1) {
				tr.is_missing = 1;
				try {
					syncMissingStmt.run(1, tr.id);
				} catch {}
			}
		} else if (tr.is_missing === 1) {
			tr.is_missing = 0;
			try {
				syncMissingStmt.run(0, tr.id);
			} catch {}
		}
	}

	let currentFolderRelative = '';
	let maxCount = 0;
	for (const [rel, count] of folderCounts.entries()) {
		if (count > maxCount) {
			maxCount = count;
			currentFolderRelative = rel;
		}
	}

	const allAlbums = getAlbums();

	return {
		album: result.album,
		tracks: result.tracks,
		allAlbums,
		currentFolderRelative,
		missingFileCount
	};
};
