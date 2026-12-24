import { json, type RequestHandler } from '@sveltejs/kit';
import { db, getAlbums, getUserPlaylists } from '$lib/server/db.js';
import { isGenericArtist } from '$lib/utils.js';
import { APP_VERSION } from '$lib/version.js';
import type { Track } from '$lib/types/index.js';

export const GET: RequestHandler = async ({ locals }) => {
	const userId = locals.user?.id || 1;

	try {
		const rawAlbums = getAlbums();

		const allTracks = db
			.prepare(
				`
			SELECT
				t.id,
				t.album_id,
				t.disc_number,
				t.track_number,
				t.title,
				t.artist,
				t.duration_ms,
				t.format,
				t.bitrate_kbps,
				t.sample_rate,
				t.bits_per_sample,
				t.quality_rating,
				t.censorship,
				t.lyrics,
				t.is_missing,
				t.play_count,
				t.last_played_at,
				a.title as album_title,
				a.artist as album_artist,
				COALESCE(t.cover_url, a.cover_url) as album_cover_url,
				a.release_year as album_year
			FROM tracks t
			JOIN albums a ON a.id = t.album_id
			ORDER BY a.artist COLLATE NOCASE ASC, a.release_year ASC, a.title COLLATE NOCASE ASC, t.disc_number ASC, t.track_number ASC
		`
			)
			.all() as Track[];

		const rawPlaylists = getUserPlaylists(userId);

		const allPlaylistTracks = db
			.prepare(
				`
			SELECT playlist_id, track_id, track_order
			FROM playlist_tracks
			ORDER BY playlist_id ASC, track_order ASC
		`
			)
			.all() as Array<{ playlist_id: number; track_id: number; track_order: number }>;

		const trackIdsByPlaylist = new Map<number, number[]>();
		for (const row of allPlaylistTracks) {
			const list = trackIdsByPlaylist.get(row.playlist_id) || [];
			list.push(row.track_id);
			trackIdsByPlaylist.set(row.playlist_id, list);
		}

		const playlists = rawPlaylists.map((pl) => ({
			id: pl.id,
			name: pl.name,
			comment: pl.comment || null,
			is_public: Boolean(pl.is_public),
			cover_url: pl.cover_url || null,
			song_count: pl.song_count || 0,
			duration_ms: pl.duration_ms || 0,
			track_ids: trackIdsByPlaylist.get(pl.id) || []
		}));

		// Build compact artist list with metadata
		const artistsMap = new Map<
			string,
			{
				name: string;
				albumIds: Set<number>;
				songCount: number;
				cover_url: string | null;
			}
		>();

		const trackCountByAlbum = new Map<number, number>();
		for (const tr of allTracks) {
			trackCountByAlbum.set(tr.album_id, (trackCountByAlbum.get(tr.album_id) || 0) + 1);
		}

		for (const alb of rawAlbums) {
			const albArtist = alb.artist?.trim() || 'Unknown Artist';
			const key = albArtist.toLowerCase();
			const isSingles = Boolean(alb.is_singles_container === 1 || alb.title?.trim().toLowerCase() === 'singles');
			let entry = artistsMap.get(key);
			if (!entry) {
				entry = {
					name: albArtist,
					albumIds: new Set<number>(),
					songCount: 0,
					cover_url: alb.cover_url || null
				};
				artistsMap.set(key, entry);
			}
			entry.songCount += trackCountByAlbum.get(alb.id) || 0;
			if (!isSingles && !entry.albumIds.has(alb.id)) {
				entry.albumIds.add(alb.id);
			}
			if (!entry.cover_url && alb.cover_url) {
				entry.cover_url = alb.cover_url;
			}
		}

		const rawMeta = db
			.prepare(
				'SELECT name, disambiguation, biography, image_url, updated_at FROM artist_metadata'
			)
			.all() as Array<{
			name: string;
			disambiguation?: string | null;
			biography?: string | null;
			image_url?: string | null;
			updated_at?: string | null;
		}>;
		const metaMap = new Map<string, (typeof rawMeta)[0]>();
		for (const m of rawMeta) {
			metaMap.set(m.name.toLowerCase(), m);
		}

		const artists = Array.from(artistsMap.values())
			.map((a) => {
				const m = metaMap.get(a.name.toLowerCase());
				const isGeneric = isGenericArtist(a.name);
				const cacheBust = m?.updated_at ? `v2_${new Date(m.updated_at).getTime()}` : 'v2';
				return {
					name: a.name,
					album_count: a.albumIds.size,
					song_count: a.songCount,
					cover_url: a.cover_url,
					avatar_url: isGeneric ? null : `/api/artists/${encodeURIComponent(a.name)}/avatar?v=${cacheBust}`,
					biography: m?.biography || null,
					disambiguation: m?.disambiguation || null
				};
			})
			.sort((a, b) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base' }));

		const albums = rawAlbums.map((alb) => ({
			id: alb.id,
			title: alb.title,
			artist: alb.artist,
			release_year: alb.release_year || null,
			genre: alb.genre || null,
			cover_url: alb.cover_url || null,
			track_count: trackCountByAlbum.get(alb.id) || 0,
			is_singles_container: Boolean(
				alb.is_singles_container === 1 || alb.title?.trim().toLowerCase() === 'singles'
			)
		}));

		return json({
			serverVersion: APP_VERSION,
			syncedAt: Date.now(),
			albums,
			tracks: allTracks,
			playlists,
			artists
		});
	} catch (err: any) {
		console.error('[Mobile Catalog] Failed:', err);
		return json({ error: err.message || 'Failed to load mobile catalog' }, { status: 500 });
	}
};
