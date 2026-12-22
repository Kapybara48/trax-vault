import fs from 'node:fs';
import path from 'node:path';
import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import { db, getAlbumById } from '$lib/server/db.js';
import {
	AUDIO_EXTENSIONS,
	getMusicDirectory,
	isPathWithin,
	resolveTrackFilePath,
	findLocalCoverArt,
	invalidateScanCache
} from '$lib/server/scanner.js';
import { computeStringSimilarity } from '$lib/utils.js';

function getCanonicalMusicDir(): string {
	const raw = getMusicDirectory();
	try {
		return fs.existsSync(raw) ? fs.realpathSync(raw) : path.resolve(raw);
	} catch {
		return path.resolve(raw);
	}
}

function toRelativeMusicPath(absPath: string, canonicalMusicDir: string): string {
	const rel = path.relative(canonicalMusicDir, absPath).replace(/\\/g, '/');
	if (!rel || rel === '.' || rel.startsWith('..')) return '';
	return rel;
}

function safeMoveFile(src: string, dest: string): void {
	fs.mkdirSync(path.dirname(dest), { recursive: true });
	try {
		fs.renameSync(src, dest);
	} catch (err: any) {
		if (err?.code === 'EXDEV') {
			fs.copyFileSync(src, dest);
			fs.unlinkSync(src);
		} else {
			throw err;
		}
	}
}

function getUniqueDestPath(destDir: string, fileName: string, ignoreSameAs?: string): string {
	const candidate = path.join(destDir, fileName);
	if (ignoreSameAs && path.resolve(candidate) === path.resolve(ignoreSameAs)) {
		return candidate;
	}
	if (!fs.existsSync(candidate)) return candidate;
	const ext = path.extname(fileName);
	const stem = path.basename(fileName, ext);
	let counter = 2;
	while (fs.existsSync(path.join(destDir, `${stem} (${counter})${ext}`))) {
		counter++;
	}
	return path.join(destDir, `${stem} (${counter})${ext}`);
}

function normName(str: string): string {
	return (str || '')
		.toLowerCase()
		.replace(/\.[a-z0-9]{2,5}$/i, '')
		.replace(/^\s*\d{1,3}[\s._-]+/, '')
		.replace(/[^a-z0-9\u00c0-\u024f]+/g, ' ')
		.trim();
}

function collectAudioFilesRecursive(dir: string, maxDepth = 4, depth = 0): string[] {
	const out: string[] = [];
	if (depth > maxDepth || !fs.existsSync(dir)) return out;
	try {
		const entries = fs.readdirSync(dir, { withFileTypes: true });
		for (const entry of entries) {
			if (entry.name.startsWith('.')) continue;
			const full = path.join(dir, entry.name);
			if (entry.isDirectory()) {
				out.push(...collectAudioFilesRecursive(full, maxDepth, depth + 1));
			} else if (entry.isFile()) {
				const ext = path.extname(entry.name).toLowerCase();
				if (AUDIO_EXTENSIONS.has(ext)) {
					out.push(full);
				}
			}
		}
	} catch {}
	return out;
}

function cleanupEmptyDir(dirPath: string, canonicalMusicDir: string): void {
	try {
		let cur = path.resolve(dirPath);
		for (let i = 0; i < 2; i++) {
			if (cur === canonicalMusicDir || !isPathWithin(cur, canonicalMusicDir)) break;
			if (!fs.existsSync(cur)) break;
			const remaining = fs.readdirSync(cur).filter((n) => !n.startsWith('.'));
			if (remaining.length > 0) break;
			fs.rmdirSync(cur);
			cur = path.dirname(cur);
		}
	} catch {}
}

function matchTracksToCandidateFiles(
	targetTracks: Array<{ id: number; title: string; file_path?: string | null; track_number: number }>,
	candidateFiles: string[]
): Map<number, string> {
	const matches = new Map<number, string>();
	const usedFiles = new Set<string>();

	const byBaseLower = new Map<string, string[]>();
	const byNormStem = new Map<string, string[]>();

	for (const f of candidateFiles) {
		const base = path.basename(f).toLowerCase();
		const arr1 = byBaseLower.get(base) || [];
		arr1.push(f);
		byBaseLower.set(base, arr1);

		const ns = normName(path.basename(f));
		if (ns) {
			const arr2 = byNormStem.get(ns) || [];
			arr2.push(f);
			byNormStem.set(ns, arr2);
		}
	}

	// Pass 1: Exact basename match
	for (const tr of targetTracks) {
		if (!tr.file_path) continue;
		const base = path.basename(tr.file_path).toLowerCase();
		const list = (byBaseLower.get(base) || []).filter((f) => !usedFiles.has(f));
		if (list.length > 0) {
			matches.set(tr.id, list[0]);
			usedFiles.add(list[0]);
		}
	}

	// Pass 2: Normalized title match against filename stem
	for (const tr of targetTracks) {
		if (matches.has(tr.id)) continue;
		const nTitle = normName(tr.title);
		if (!nTitle) continue;
		const list = (byNormStem.get(nTitle) || []).filter((f) => !usedFiles.has(f));
		if (list.length > 0) {
			matches.set(tr.id, list[0]);
			usedFiles.add(list[0]);
		}
	}

	// Pass 3: Fuzzy similarity match
	const remainingFiles = candidateFiles.filter((f) => !usedFiles.has(f));
	for (const tr of targetTracks) {
		if (matches.has(tr.id)) continue;
		const nTitle = normName(tr.title);
		const nOldBase = tr.file_path ? normName(path.basename(tr.file_path)) : '';
		let bestFile: string | null = null;
		let bestScore = 0;

		for (const f of remainingFiles) {
			if (usedFiles.has(f)) continue;
			const fNorm = normName(path.basename(f));
			const s1 = nTitle ? computeStringSimilarity(nTitle, fNorm) : 0;
			const s2 = nOldBase ? computeStringSimilarity(nOldBase, fNorm) : 0;
			const score = Math.max(s1, s2);
			if (score > bestScore) {
				bestScore = score;
				bestFile = f;
			}
		}

		if (bestFile && bestScore >= 0.72) {
			matches.set(tr.id, bestFile);
			usedFiles.add(bestFile);
		}
	}

	return matches;
}

export const GET: RequestHandler = async ({ params }) => {
	const albumId = parseInt(params.id, 10);
	if (isNaN(albumId)) {
		return json({ error: 'Invalid album ID' }, { status: 400 });
	}

	const albumData = getAlbumById(albumId);
	if (!albumData) {
		return json({ error: 'Album not found' }, { status: 404 });
	}

	const canonicalMusicDir = getCanonicalMusicDir();
	const missingTrackIds: number[] = [];
	const folderCounts = new Map<string, number>();
	let totalWithPath = 0;

	const updateMissingStmt = db.prepare(`UPDATE tracks SET is_missing = ? WHERE id = ?`);

	for (const tr of albumData.tracks) {
		if (!tr.file_path) continue;
		totalWithPath++;
		const resolved = resolveTrackFilePath(tr);
		const exists = Boolean(resolved && fs.existsSync(resolved));
		const dirForCount = path.dirname(resolved || tr.file_path);
		const relDir = toRelativeMusicPath(dirForCount, canonicalMusicDir);
		folderCounts.set(relDir, (folderCounts.get(relDir) || 0) + 1);

		if (!exists) {
			missingTrackIds.push(tr.id);
			if (tr.is_missing !== 1) {
				updateMissingStmt.run(1, tr.id);
			}
		} else if (tr.is_missing === 1) {
			updateMissingStmt.run(0, tr.id);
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

	return json({
		currentFolderRelative,
		totalWithPath,
		missingCount: missingTrackIds.length,
		missingTrackIds
	});
};

export const POST: RequestHandler = async ({ params, request }) => {
	const albumId = parseInt(params.id, 10);
	if (isNaN(albumId)) {
		return json({ error: 'Invalid album ID' }, { status: 400 });
	}

	const albumData = getAlbumById(albumId);
	if (!albumData) {
		return json({ error: 'Album not found' }, { status: 404 });
	}

	try {
		const body = await request.json();
		const mode = body.mode as 'move' | 'relink' | 'auto_find';
		const requestedTrackIds: number[] | null =
			Array.isArray(body.trackIds) && body.trackIds.length > 0
				? body.trackIds.map((x: any) => Number(x)).filter((n: number) => Number.isInteger(n) && n > 0)
				: null;

		const canonicalMusicDir = getCanonicalMusicDir();
		const targetTracks = requestedTrackIds
			? albumData.tracks.filter((t) => requestedTrackIds.includes(t.id))
			: albumData.tracks;

		if (targetTracks.length === 0) {
			return json({ error: 'No matching tracks found for this album' }, { status: 400 });
		}

		if (mode === 'move') {
			const relPath = typeof body.targetRelativePath === 'string' ? body.targetRelativePath.trim() : '';
			const cleanedRel = relPath.replace(/^\/+|\/+$/g, '');
			const destDir = cleanedRel ? path.resolve(canonicalMusicDir, cleanedRel) : canonicalMusicDir;

			if (destDir !== canonicalMusicDir && !isPathWithin(destDir, canonicalMusicDir)) {
				return json({ error: 'Destination folder must stay inside /music' }, { status: 403 });
			}

			fs.mkdirSync(destDir, { recursive: true });

			const isMovingWholeAlbum = !requestedTrackIds || targetTracks.length === albumData.tracks.length;
			const oldDirs = new Set<string>();
			let movedCount = 0;
			let skippedCount = 0;

			const updateTrackStmt = db.prepare(
				`UPDATE tracks SET file_path = ?, is_missing = 0, cover_url = COALESCE(?, cover_url) WHERE id = ?`
			);

			const tx = db.transaction(() => {
				for (const tr of targetTracks) {
					if (!tr.file_path) {
						skippedCount++;
						continue;
					}
					const srcPath = resolveTrackFilePath(tr);
					if (!srcPath || !fs.existsSync(srcPath) || !isPathWithin(srcPath, canonicalMusicDir)) {
						skippedCount++;
						continue;
					}

					const srcDir = path.dirname(srcPath);
					const baseName = path.basename(srcPath);
					const destPath = getUniqueDestPath(destDir, baseName, srcPath);

					if (path.resolve(srcPath) !== path.resolve(destPath)) {
						oldDirs.add(srcDir);
						safeMoveFile(srcPath, destPath);

						const srcStem = path.basename(srcPath, path.extname(srcPath));
						const destStem = path.basename(destPath, path.extname(destPath));

						// Move companion lyrics (.lrc / .txt)
						for (const ext of ['.lrc', '.txt', '.LRC', '.TXT']) {
							const compSrc = path.join(srcDir, `${srcStem}${ext}`);
							if (fs.existsSync(compSrc)) {
								try {
									safeMoveFile(compSrc, path.join(destDir, `${destStem}${ext.toLowerCase()}`));
								} catch {}
							}
						}

						// Move companion per-song artwork (<stem>.jpg/.png/.webp)
						let updatedCoverUrl: string | null = null;
						for (const ext of ['.jpg', '.jpeg', '.png', '.webp']) {
							const artSrc = path.join(srcDir, `${srcStem}${ext}`);
							if (fs.existsSync(artSrc)) {
								const artDest = path.join(destDir, `${destStem}${ext}`);
								try {
									safeMoveFile(artSrc, artDest);
									updatedCoverUrl = `/api/library/cover?path=${encodeURIComponent(artDest)}`;
								} catch {}
								break;
							}
						}

						updateTrackStmt.run(destPath, updatedCoverUrl, tr.id);
						movedCount++;
					} else {
						// Already in target folder
						updateTrackStmt.run(destPath, null, tr.id);
						movedCount++;
					}
				}

				// If moving the whole album, also move local cover.jpg / folder.jpg / front.jpg
				if (isMovingWholeAlbum && oldDirs.size > 0) {
					let movedAlbumCoverPath: string | null = null;
					for (const oldDir of oldDirs) {
						if (path.resolve(oldDir) === path.resolve(destDir)) continue;
						for (const name of ['cover.jpg', 'cover.jpeg', 'cover.png', 'cover.webp', 'folder.jpg', 'folder.png', 'front.jpg', 'front.png']) {
							const srcCover = path.join(oldDir, name);
							if (fs.existsSync(srcCover)) {
								const destCover = path.join(destDir, name);
								try {
									if (!fs.existsSync(destCover)) {
										safeMoveFile(srcCover, destCover);
									}
									if (!movedAlbumCoverPath) movedAlbumCoverPath = destCover;
								} catch {}
							}
						}
					}
					if (
						movedAlbumCoverPath &&
						albumData.album.cover_url &&
						albumData.album.cover_url.startsWith('/api/library/cover')
					) {
						db.prepare(`UPDATE albums SET cover_url = ? WHERE id = ?`).run(
							`/api/library/cover?path=${encodeURIComponent(movedAlbumCoverPath)}`,
							albumId
						);
					}
				}
			});

			tx();

			for (const oldDir of oldDirs) {
				cleanupEmptyDir(oldDir, canonicalMusicDir);
			}

			invalidateScanCache();

			return json({
				success: true,
				mode: 'move',
				movedCount,
				skippedCount,
				newFolderRelative: toRelativeMusicPath(destDir, canonicalMusicDir)
			});
		}

		if (mode === 'relink') {
			const relPath = typeof body.targetRelativePath === 'string' ? body.targetRelativePath.trim() : '';
			const cleanedRel = relPath.replace(/^\/+|\/+$/g, '');
			const targetDir = cleanedRel ? path.resolve(canonicalMusicDir, cleanedRel) : canonicalMusicDir;

			if (targetDir !== canonicalMusicDir && !isPathWithin(targetDir, canonicalMusicDir)) {
				return json({ error: 'Selected folder must be inside /music' }, { status: 403 });
			}
			if (!fs.existsSync(targetDir)) {
				return json({ error: 'Selected folder does not exist on disk' }, { status: 404 });
			}

			const candidateFiles = collectAudioFilesRecursive(targetDir, 2);
			if (candidateFiles.length === 0) {
				return json({ error: 'No audio files found in the selected folder' }, { status: 400 });
			}

			const matches = matchTracksToCandidateFiles(targetTracks, candidateFiles);
			const updateStmt = db.prepare(`UPDATE tracks SET file_path = ?, is_missing = 0 WHERE id = ?`);

			const tx = db.transaction(() => {
				for (const [trackId, newPath] of matches.entries()) {
					updateStmt.run(newPath, trackId);
				}

				const localCover = findLocalCoverArt(targetDir);
				if (
					localCover &&
					(!albumData.album.cover_url || albumData.album.cover_url.startsWith('/api/library/cover'))
				) {
					db.prepare(`UPDATE albums SET cover_url = ? WHERE id = ?`).run(localCover, albumId);
				}
			});
			tx();

			invalidateScanCache();

			return json({
				success: true,
				mode: 'relink',
				relinkedCount: matches.size,
				unmatchedCount: targetTracks.length - matches.size,
				newFolderRelative: toRelativeMusicPath(targetDir, canonicalMusicDir)
			});
		}

		if (mode === 'auto_find') {
			const missingTracks = targetTracks.filter((tr) => {
				if (!tr.file_path) return true;
				const resolved = resolveTrackFilePath(tr);
				return !resolved || !fs.existsSync(resolved);
			});

			const toFind = missingTracks.length > 0 ? missingTracks : targetTracks;
			const allMusicFiles = collectAudioFilesRecursive(canonicalMusicDir, 6);
			if (allMusicFiles.length === 0) {
				return json({ error: 'No audio files found in /music' }, { status: 404 });
			}

			// Group all files by folder and score which folder contains the most matching tracks
			const byFolder = new Map<string, string[]>();
			for (const f of allMusicFiles) {
				const dir = path.dirname(f);
				const list = byFolder.get(dir) || [];
				list.push(f);
				byFolder.set(dir, list);
			}

			let bestFolder: string | null = null;
			let bestMatches = new Map<number, string>();

			for (const [dir, files] of byFolder.entries()) {
				const folderMatches = matchTracksToCandidateFiles(toFind, files);
				if (folderMatches.size > bestMatches.size) {
					bestMatches = folderMatches;
					bestFolder = dir;
				}
			}

			// Fallback: if tracks were scattered across different folders, match globally
			if (bestMatches.size < toFind.length) {
				const globalMatches = matchTracksToCandidateFiles(toFind, allMusicFiles);
				if (globalMatches.size > bestMatches.size) {
					bestMatches = globalMatches;
					const firstFound = Array.from(globalMatches.values())[0];
					bestFolder = firstFound ? path.dirname(firstFound) : bestFolder;
				}
			}

			if (bestMatches.size === 0) {
				return json(
					{ error: 'Could not automatically locate moved files in /music. Try pointing to the folder manually.' },
					{ status: 404 }
				);
			}

			const updateStmt = db.prepare(`UPDATE tracks SET file_path = ?, is_missing = 0 WHERE id = ?`);
			const tx = db.transaction(() => {
				for (const [trackId, newPath] of bestMatches.entries()) {
					updateStmt.run(newPath, trackId);
				}
				if (bestFolder) {
					const localCover = findLocalCoverArt(bestFolder);
					if (
						localCover &&
						(!albumData.album.cover_url || albumData.album.cover_url.startsWith('/api/library/cover'))
					) {
						db.prepare(`UPDATE albums SET cover_url = ? WHERE id = ?`).run(localCover, albumId);
					}
				}
			});
			tx();

			invalidateScanCache();

			return json({
				success: true,
				mode: 'auto_find',
				relinkedCount: bestMatches.size,
				unmatchedCount: toFind.length - bestMatches.size,
				detectedFolder: bestFolder ? toRelativeMusicPath(bestFolder, canonicalMusicDir) : ''
			});
		}

		return json({ error: 'Invalid mode. Use "move", "relink", or "auto_find".' }, { status: 400 });
	} catch (err: any) {
		console.error('Failed to relocate album/tracks:', err);
		return json({ error: err?.message || 'Failed to relocate files' }, { status: 500 });
	}
};
