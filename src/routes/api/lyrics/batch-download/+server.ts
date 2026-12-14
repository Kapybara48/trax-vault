import fs from 'node:fs';
import path from 'node:path';
import type { RequestHandler } from './$types.js';
import { db, saveTrackLyrics } from '$lib/server/db.js';
import {
	findCompanionLyricsFile,
	resolveTrackFilePath,
	stripLrcMetadataHeaders,
	isInstrumentalLyrics,
	isCensoredLyrics,
	getMusicDirectory,
	isPathWithin
} from '$lib/server/scanner.js';
import { APP_VERSION } from '$lib/version.js';
import type { Track, LyricsStatus } from '$lib/types/index.js';

const USER_AGENT = `TraxVault/${APP_VERSION} (https://github.com/Kapybara48/trax-vault)`;

interface CandidateResult {
	id: number;
	trackName: string;
	artistName: string;
	albumName?: string | null;
	duration: number;
	instrumental: boolean;
	syncedLyrics?: string | null;
	plainLyrics?: string | null;
}

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

function cleanTitleForSearch(title: string): string {
	return title
		.replace(/\s*[\(\[]\s*(feat\.?|ft\.?|featuring|with|remaster(?:ed)?|explicit|clean|deluxe|bonus track|album version|radio edit)[^\)\]]*[\)\]]/gi, '')
		.replace(/\s+-\s+(remaster(?:ed)?|single version|radio edit|explicit|clean).*$/i, '')
		.replace(/\s+/g, ' ')
		.trim();
}

async function fetchLrclibWithRetry(
	url: string,
	signal?: AbortSignal,
	maxRetries = 3
): Promise<{ response: Response | null; wasThrottled: boolean }> {
	let wasThrottled = false;

	for (let attempt = 0; attempt <= maxRetries; attempt++) {
		if (signal?.aborted) return { response: null, wasThrottled };

		try {
			const timeoutSignal = AbortSignal.timeout(15000);
			const combinedSignal = signal ? AbortSignal.any([signal, timeoutSignal]) : timeoutSignal;
			const res = await fetch(url, {
				headers: { 'User-Agent': USER_AGENT },
				signal: combinedSignal
			});

			// 2xx or 404 (genuinely not found) -> return immediately
			if (res.ok || res.status === 404) {
				return { response: res, wasThrottled };
			}

			// Retry on rate limit (429) or transient server errors (5xx)
			if (res.status === 429 || res.status >= 500) {
				wasThrottled = true;
				if (attempt < maxRetries) {
					const retryAfterSec = Number(res.headers.get('retry-after'));
					const backoffMs =
						Number.isFinite(retryAfterSec) && retryAfterSec > 0
							? Math.min(retryAfterSec * 1000, 15000)
							: 1200 * Math.pow(2, attempt); // 1.2s, 2.4s, 4.8s
					await sleep(backoffMs);
					continue;
				}
			}

			return { response: res, wasThrottled };
		} catch (err: any) {
			if (signal?.aborted) return { response: null, wasThrottled };
			wasThrottled = true;
			if (attempt < maxRetries) {
				await sleep(1200 * Math.pow(2, attempt));
				continue;
			}
		}
	}

	return { response: null, wasThrottled };
}

async function queryLrclib(
	title: string,
	artist: string,
	album: string,
	durationMs: number | null,
	signal?: AbortSignal
): Promise<{ candidate: CandidateResult | null; wasThrottled: boolean }> {
	const durationSec = durationMs ? Math.round(durationMs / 1000) : 0;
	let wasThrottled = false;

	// 1. Try exact match query
	if (title.trim()) {
		const getParams = new URLSearchParams();
		getParams.set('track_name', title.trim());
		if (artist.trim()) getParams.set('artist_name', artist.trim());
		if (album.trim()) getParams.set('album_name', album.trim());
		if (durationSec > 0) getParams.set('duration', durationSec.toString());

		const { response: res, wasThrottled: t1 } = await fetchLrclibWithRetry(
			`https://lrclib.net/api/get?${getParams.toString()}`,
			signal
		);
		if (t1) wasThrottled = true;
		if (res?.ok) {
			try {
				const data = await res.json();
				if (data && data.id) {
					return {
						candidate: {
							id: data.id,
							trackName: data.trackName || title,
							artistName: data.artistName || artist,
							albumName: data.albumName || album,
							duration: data.duration || durationSec,
							instrumental: Boolean(data.instrumental),
							syncedLyrics: data.syncedLyrics || null,
							plainLyrics: data.plainLyrics || null
						},
						wasThrottled
					};
				}
			} catch {}
		}
	}

	// 2. Try search query (raw title, then cleaned title fallback if different)
	const rawQuery = [artist.trim(), title.trim()].filter(Boolean).join(' ');
	const cleanedTitle = cleanTitleForSearch(title);
	const cleanedQuery =
		cleanedTitle && cleanedTitle.toLowerCase() !== title.trim().toLowerCase()
			? [artist.trim(), cleanedTitle].filter(Boolean).join(' ')
			: '';

	const searchQueries = [rawQuery, cleanedQuery].filter(Boolean);

	for (const query of searchQueries) {
		if (signal?.aborted) break;
		const { response: searchRes, wasThrottled: t2 } = await fetchLrclibWithRetry(
			`https://lrclib.net/api/search?q=${encodeURIComponent(query)}`,
			signal
		);
		if (t2) wasThrottled = true;
		if (searchRes?.ok) {
			try {
				const results = await searchRes.json();
				if (Array.isArray(results) && results.length > 0) {
					// Prefer synced lyrics or instrumental with closest duration match
					const scored = [...results].sort((a, b) => {
						const aGood = a.syncedLyrics || a.instrumental ? 1 : 0;
						const bGood = b.syncedLyrics || b.instrumental ? 1 : 0;
						if (aGood !== bGood) return bGood - aGood;
						if (durationSec > 0) {
							const aDiff = Math.abs((a.duration || 0) - durationSec);
							const bDiff = Math.abs((b.duration || 0) - durationSec);
							return aDiff - bDiff;
						}
						return 0;
					});
					const candidate = scored[0];
					if (candidate && candidate.id) {
						return {
							candidate: {
								id: candidate.id,
								trackName: candidate.trackName || title,
								artistName: candidate.artistName || artist,
								albumName: candidate.albumName || album,
								duration: candidate.duration || durationSec,
								instrumental: Boolean(candidate.instrumental),
								syncedLyrics: candidate.syncedLyrics || null,
								plainLyrics: candidate.plainLyrics || null
							},
							wasThrottled
						};
					}
				}
			} catch {}
		}
	}

	return { candidate: null, wasThrottled };
}

export const POST: RequestHandler = async ({ request }) => {
	let body: {
		albumId?: number | null;
		onlySynced?: boolean;
		saveToDisk?: boolean;
	};

	try {
		body = await request.json();
	} catch {
		body = {};
	}

	const albumId = body.albumId && !isNaN(body.albumId) ? body.albumId : null;
	const onlySynced = body.onlySynced !== false; // Default true
	const saveToDisk = body.saveToDisk !== false; // Default true

	// Build query for candidate tracks
	let sql = `
		SELECT 
			t.id, t.album_id, t.disc_number, t.track_number, t.title, t.artist, t.duration_ms, 
			t.format, t.lyrics, t.file_path, t.needs_attention, t.manually_checked,
			a.title as album_title, a.artist as album_artist
		FROM tracks t
		JOIN albums a ON a.id = t.album_id
		WHERE (t.is_missing = 0 OR t.is_missing IS NULL)
		  AND t.lyrics NOT IN ('synced_lrc', 'instrumental')
	`;

	const params: (number | string)[] = [];
	if (albumId) {
		sql += ' AND t.album_id = ?';
		params.push(albumId);
	}

	sql += ' ORDER BY a.artist COLLATE NOCASE, a.release_year, a.title COLLATE NOCASE, t.disc_number, t.track_number';

	const tracks = db.prepare(sql).all(...params) as Array<
		Track & { album_title: string; album_artist: string }
	>;

	const musicDir = getMusicDirectory();
	let canonicalMusicDir: string;
	try {
		canonicalMusicDir = fs.existsSync(musicDir) ? fs.realpathSync(musicDir) : path.resolve(musicDir);
	} catch {
		canonicalMusicDir = path.resolve(musicDir);
	}

	// Create SSE stream response
	const stream = new ReadableStream({
		async start(controller) {
			const encoder = new TextEncoder();
			function sendEvent(data: Record<string, any>) {
				try {
					controller.enqueue(encoder.encode(`data: ${JSON.stringify(data)}\n\n`));
				} catch {
					// Client disconnected
				}
			}

			sendEvent({
				type: 'start',
				total: tracks.length,
				albumId
			});

			let syncedCount = 0;
			let instrumentalCount = 0;
			let plainCount = 0;
			let notFoundCount = 0;
			let errorCount = 0;

			for (let i = 0; i < tracks.length; i++) {
				if (request.signal.aborted) {
					break;
				}

				const track = tracks[i];
				const effectiveArtist = track.artist || track.album_artist || '';
				const effectiveTitle = track.title;
				const effectiveAlbum = track.album_title || '';

				let wasThrottled = false;
				try {
					const lookup = await queryLrclib(
						effectiveTitle,
						effectiveArtist,
						effectiveAlbum,
						track.duration_ms,
						request.signal
					);
					const candidate = lookup.candidate;
					wasThrottled = lookup.wasThrottled;

					if (!candidate) {
						notFoundCount++;
						sendEvent({
							type: 'progress',
							current: i + 1,
							total: tracks.length,
							trackId: track.id,
							title: track.title,
							artist: effectiveArtist,
							album: effectiveAlbum,
							status: 'not_found',
							message: 'No lyrics match found on LRCLIB'
						});
					} else if (candidate.instrumental || isInstrumentalLyrics(candidate.syncedLyrics || candidate.plainLyrics || '')) {
						// Instrumental song detected
						const lyricsContent = '[00:00.00]♪';
						let savedDisk = false;

						if (saveToDisk) {
							const audioPath = resolveTrackFilePath(track);
							if (audioPath) {
								const dir = path.dirname(audioPath);
								let canonicalDir: string;
								try {
									canonicalDir = fs.existsSync(dir) ? fs.realpathSync(dir) : path.resolve(dir);
								} catch {
									canonicalDir = path.resolve(dir);
								}

								if (isPathWithin(canonicalDir, canonicalMusicDir) || canonicalDir === canonicalMusicDir) {
									const existingCompanion = findCompanionLyricsFile(audioPath, track.title);
									const base = path.basename(audioPath, path.extname(audioPath));
									const companionPath = existingCompanion ? existingCompanion.filePath : path.join(dir, `${base}.lrc`);
									try {
										fs.writeFileSync(companionPath, lyricsContent, 'utf-8');
										savedDisk = true;
									} catch {}
								}
							}
						}

						saveTrackLyrics(track.id, lyricsContent, 'instrumental');
						instrumentalCount++;

						sendEvent({
							type: 'progress',
							current: i + 1,
							total: tracks.length,
							trackId: track.id,
							title: track.title,
							artist: effectiveArtist,
							album: effectiveAlbum,
							status: 'instrumental',
							lyricsStatus: 'instrumental',
							savedToDisk: savedDisk,
							message: 'Marked as instrumental [00:00.00]♪'
						});
					} else if (candidate.syncedLyrics) {
						// Synced lyrics found
						const cleanedLyrics = stripLrcMetadataHeaders(candidate.syncedLyrics);
						const lyricsStatus: LyricsStatus = isCensoredLyrics(cleanedLyrics) ? 'censored_lrc' : 'synced_lrc';
						let savedDisk = false;

						if (saveToDisk) {
							const audioPath = resolveTrackFilePath(track);
							if (audioPath) {
								const dir = path.dirname(audioPath);
								let canonicalDir: string;
								try {
									canonicalDir = fs.existsSync(dir) ? fs.realpathSync(dir) : path.resolve(dir);
								} catch {
									canonicalDir = path.resolve(dir);
								}

								if (isPathWithin(canonicalDir, canonicalMusicDir) || canonicalDir === canonicalMusicDir) {
									const existingCompanion = findCompanionLyricsFile(audioPath, track.title);
									const base = path.basename(audioPath, path.extname(audioPath));
									const companionPath = existingCompanion ? existingCompanion.filePath : path.join(dir, `${base}.lrc`);
									try {
										fs.writeFileSync(companionPath, cleanedLyrics, 'utf-8');
										savedDisk = true;
									} catch {}
								}
							}
						}

						saveTrackLyrics(track.id, cleanedLyrics, lyricsStatus);
						syncedCount++;

						sendEvent({
							type: 'progress',
							current: i + 1,
							total: tracks.length,
							trackId: track.id,
							title: track.title,
							artist: effectiveArtist,
							album: effectiveAlbum,
							status: 'synced',
							lyricsStatus,
							savedToDisk: savedDisk,
							message: lyricsStatus === 'censored_lrc' ? 'Saved censored synced LRC' : 'Saved synced LRC'
						});
					} else if (candidate.plainLyrics && !onlySynced) {
						// Plain text lyrics found and user opted to allow plain lyrics
						const cleanedLyrics = stripLrcMetadataHeaders(candidate.plainLyrics);
						let savedDisk = false;

						if (saveToDisk) {
							const audioPath = resolveTrackFilePath(track);
							if (audioPath) {
								const dir = path.dirname(audioPath);
								let canonicalDir: string;
								try {
									canonicalDir = fs.existsSync(dir) ? fs.realpathSync(dir) : path.resolve(dir);
								} catch {
									canonicalDir = path.resolve(dir);
								}

								if (isPathWithin(canonicalDir, canonicalMusicDir) || canonicalDir === canonicalMusicDir) {
									const existingCompanion = findCompanionLyricsFile(audioPath, track.title);
									const base = path.basename(audioPath, path.extname(audioPath));
									const companionPath = existingCompanion ? existingCompanion.filePath : path.join(dir, `${base}.txt`);
									try {
										fs.writeFileSync(companionPath, cleanedLyrics, 'utf-8');
										savedDisk = true;
									} catch {}
								}
							}
						}

						saveTrackLyrics(track.id, cleanedLyrics, 'plain_txt');
						plainCount++;

						sendEvent({
							type: 'progress',
							current: i + 1,
							total: tracks.length,
							trackId: track.id,
							title: track.title,
							artist: effectiveArtist,
							album: effectiveAlbum,
							status: 'plain',
							lyricsStatus: 'plain_txt',
							savedToDisk: savedDisk,
							message: 'Saved plain text lyrics'
						});
					} else {
						// Candidate only had plain lyrics, but onlySynced was requested
						notFoundCount++;
						sendEvent({
							type: 'progress',
							current: i + 1,
							total: tracks.length,
							trackId: track.id,
							title: track.title,
							artist: effectiveArtist,
							album: effectiveAlbum,
							status: 'skipped',
							message: 'Only plain lyrics found on LRCLIB (synced lyrics required)'
						});
					}
				} catch (err: any) {
					errorCount++;
					sendEvent({
						type: 'progress',
						current: i + 1,
						total: tracks.length,
						trackId: track.id,
						title: track.title,
						artist: effectiveArtist,
						album: effectiveAlbum,
						status: 'error',
						message: err.message || 'Error downloading lyrics'
					});
				}

				// Polite rate limit pacing between queries (slows down extra if LRCLIB throttled us)
				await sleep(wasThrottled ? 1200 : 350);
			}

			sendEvent({
				type: 'complete',
				summary: {
					total: tracks.length,
					syncedCount,
					instrumentalCount,
					plainCount,
					notFoundCount,
					errorCount
				}
			});

			try {
				controller.close();
			} catch {}
		}
	});

	return new Response(stream, {
		headers: {
			'Content-Type': 'text/event-stream; charset=utf-8',
			'Cache-Control': 'no-cache, no-transform',
			Connection: 'keep-alive'
		}
	});
};
