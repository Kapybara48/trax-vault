import fs from 'node:fs';
import path from 'node:path';
import { json, type RequestHandler } from '@sveltejs/kit';
import { db, getTrackById, updateTrack } from '$lib/server/db.js';
import {
	getMusicDirectory,
	isPathWithin,
	resolveTrackFilePath,
	invalidateScanCache
} from '$lib/server/scanner.js';
import {
	writeTagsToAudioFile,
	sanitizeFilename,
	renameAudioAndCompanionFiles,
	saveUploadedCoverImage
} from '$lib/server/tagger.js';

export const POST: RequestHandler = async ({ request, locals }) => {
	if (!locals.user || !locals.permissions?.manage_tagger) {
		return json({ error: 'Forbidden: Tagger permission required' }, { status: 403 });
	}

	let body: any;
	try {
		body = await request.json();
	} catch {
		return json({ error: 'Invalid JSON payload' }, { status: 400 });
	}

	const items: Array<{
		trackId?: number | null;
		filePath?: string | null;
		title: string;
		artist: string;
		year?: number | null;
		trackNumber?: number;
		coverUrl?: string | null;
	}> = Array.isArray(body?.items) ? body.items : [];

	if (items.length === 0) {
		return json({ error: 'No tracks selected to tag' }, { status: 400 });
	}

	const albumTitle = (typeof body?.albumTitle === 'string' && body.albumTitle.trim()) || 'Singles';
	const albumArtist = typeof body?.albumArtist === 'string' ? body.albumArtist.trim() : '';
	const renameFiles = Boolean(body?.renameFiles);
	const writeToDisk = body?.writeToDisk !== false;

	const musicDir = getMusicDirectory();
	let canonicalMusicDir: string;
	try {
		canonicalMusicDir = fs.existsSync(musicDir) ? fs.realpathSync(musicDir) : path.resolve(musicDir);
	} catch {
		canonicalMusicDir = path.resolve(musicDir);
	}

	let updatedCount = 0;
	const errors: string[] = [];

	for (let i = 0; i < items.length; i++) {
		const item = items[i];
		const nextTitle = String(item.title || '').trim();
		const nextArtist = String(item.artist || '').trim();
		const nextYear = typeof item.year === 'number' && Number.isFinite(item.year) ? item.year : undefined;
		const nextTrackNum = typeof item.trackNumber === 'number' && item.trackNumber > 0 ? item.trackNumber : i + 1;

		if (!nextTitle) continue;

		let resolvedPath: string | null = null;
		if (item.trackId) {
			const dbTrack = getTrackById(item.trackId);
			if (dbTrack) {
				resolvedPath = resolveTrackFilePath(dbTrack);
			}
		}
		if (!resolvedPath && item.filePath) {
			const candidate = path.resolve(item.filePath);
			if (fs.existsSync(candidate)) {
				resolvedPath = candidate;
			}
		}

		let finalPath = resolvedPath;

		if (writeToDisk && resolvedPath && fs.existsSync(resolvedPath)) {
			let canonicalFilePath: string;
			try {
				canonicalFilePath = fs.realpathSync(resolvedPath);
			} catch {
				canonicalFilePath = path.resolve(resolvedPath);
			}

			if (!isPathWithin(canonicalFilePath, canonicalMusicDir)) {
				errors.push(`Skipped "${nextTitle}": file is outside music directory`);
				continue;
			}

			const tagRes = await writeTagsToAudioFile(canonicalFilePath, {
				title: nextTitle,
				artist: nextArtist || albumArtist || 'Unknown Artist',
				albumArtist: albumArtist || nextArtist || 'Unknown Artist',
				album: albumTitle,
				year: nextYear,
				track: nextTrackNum,
				disc: 1
			});

			if (!tagRes.success) {
				errors.push(`Tag write failed for "${nextTitle}": ${tagRes.error || 'Unknown error'}`);
				continue;
			}

			if (renameFiles) {
				const ext = path.extname(canonicalFilePath);
				const cleanStem = sanitizeFilename(nextTitle) || `Track ${nextTrackNum}`;
				const desiredFilename = `${cleanStem}${ext}`;
				const renameRes = renameAudioAndCompanionFiles(canonicalFilePath, desiredFilename);
				if (renameRes.success && renameRes.newFilePath) {
					finalPath = renameRes.newFilePath;
				}
			}
		}

		// Resolve per-track cover art: cache locally AND save companion <songStem>.jpg next to audio file on disk
		let resolvedCoverUrl: string | undefined = undefined;
		let coverBytes: Buffer | null = null;

		if (typeof item.coverUrl === 'string' && item.coverUrl.trim()) {
			const rawCover = item.coverUrl.trim();
			if (rawCover.startsWith('/api/library/cover')) {
				resolvedCoverUrl = rawCover;
				try {
					const parsed = new URL(rawCover, 'http://localhost');
					const localCoverPath = parsed.searchParams.get('path');
					if (localCoverPath && fs.existsSync(localCoverPath)) {
						coverBytes = fs.readFileSync(localCoverPath);
					}
				} catch {}
			} else if (rawCover.startsWith('/api/')) {
				resolvedCoverUrl = rawCover;
			} else if (/^https?:\/\//i.test(rawCover)) {
				try {
					const ctrl = new AbortController();
					const timer = setTimeout(() => ctrl.abort(), 8000);
					try {
						const coverRes = await fetch(rawCover, { signal: ctrl.signal });
						if (coverRes.ok) {
							const buf = Buffer.from(await coverRes.arrayBuffer());
							if (buf.byteLength > 1000) {
								coverBytes = buf;
								const saved = await saveUploadedCoverImage(buf, {
									filename: `single-${item.trackId || i}.jpg`,
									mimeType: coverRes.headers.get('content-type') || 'image/jpeg'
								});
								if (saved.success && saved.coverUrl) {
									resolvedCoverUrl = saved.coverUrl;
								}
							}
						}
					} finally {
						clearTimeout(timer);
					}
				} catch {}
			}
		}

		// Save companion <songStem>.jpg alongside the audio file so Scanner & unimported folders preserve per-song covers
		if (coverBytes && finalPath && fs.existsSync(finalPath)) {
			try {
				const audioDir = path.dirname(finalPath);
				const audioStem = path.basename(finalPath, path.extname(finalPath));
				const companionCoverPath = path.join(audioDir, `${audioStem}.jpg`);
				if (isPathWithin(companionCoverPath, canonicalMusicDir)) {
					fs.writeFileSync(companionCoverPath, coverBytes);
					resolvedCoverUrl = `/api/library/cover?path=${encodeURIComponent(companionCoverPath)}&v=${Date.now()}`;
				}
			} catch (err) {
				console.warn('Could not save companion track cover image:', err);
			}
		}

		if (item.trackId) {
			try {
				updateTrack(item.trackId, {
					title: nextTitle,
					artist: nextArtist && nextArtist.toLowerCase() !== albumArtist.toLowerCase() ? nextArtist : null,
					track_number: nextTrackNum,
					...(finalPath ? { file_path: finalPath } : {}),
					...(resolvedCoverUrl !== undefined ? { cover_url: resolvedCoverUrl } : {})
				});
				db.prepare(`UPDATE tracks SET manually_checked = 1 WHERE id = ?`).run(item.trackId);
			} catch (err: any) {
				errors.push(`DB update failed for "${nextTitle}": ${err?.message || 'Error'}`);
				continue;
			}
		}

		updatedCount++;
	}

	try {
		invalidateScanCache();
	} catch {}

	return json({
		success: true,
		updatedCount,
		errors
	});
};
