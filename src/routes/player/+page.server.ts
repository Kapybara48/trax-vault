import type { PageServerLoad } from './$types.js';
import { db, getAlbums, getUserPlaylists } from '$lib/server/db.js';
import { encodeArtistId } from '$lib/server/subsonic/artist.js';
import { isGenericArtist, isSinglesAlbum } from '$lib/utils.js';
import type { Album, Track, Playlist } from '$lib/types/index.js';

export interface PlayerAlbum extends Album {
	tracks: Track[];
}

export interface PlayerPlaylist extends Playlist {
	song_count: number;
	duration_ms: number;
	cover_url: string | null;
	tracks: Track[];
	is_liked_playlist?: boolean;
}

export interface PlayerArtist {
	name: string;
	album_count: number;
	song_count: number;
	cover_url: string | null;
	avatar_url?: string | null;
	image_url?: string | null;
	disambiguation?: string | null;
	biography?: string | null;
	musicbrainz_id?: string | null;
	lastfm_url?: string | null;
	albums: PlayerAlbum[];
	singles: Track[];
	tracks: Track[];
}

function parseTimestampSeconds(raw: string | null): number | null {
	if (!raw) return null;
	const s = raw.trim().toLowerCase();
	if (!s) return null;
	if (/^\d+$/.test(s)) {
		const n = parseInt(s, 10);
		return n > 0 ? n : null;
	}
	// Support mm:ss or hh:mm:ss
	if (/^\d+:\d{1,2}(:\d{1,2})?$/.test(s)) {
		const parts = s.split(':').map((p) => parseInt(p, 10));
		if (parts.length === 2) return parts[0] * 60 + parts[1];
		if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
	}
	// Support 1h2m3s style
	const match = s.match(/^(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s?)?$/);
	if (match && (match[1] || match[2] || match[3])) {
		const total = (parseInt(match[1] || '0', 10) * 3600) + (parseInt(match[2] || '0', 10) * 60) + parseInt(match[3] || '0', 10);
		return total > 0 ? total : null;
	}
	return null;
}

export const load: PageServerLoad = async ({ url, locals }) => {
	const initialAlbumId = url.searchParams.get('albumId') ? parseInt(url.searchParams.get('albumId')!, 10) : null;
	const initialTrackId = url.searchParams.get('trackId') ? parseInt(url.searchParams.get('trackId')!, 10) : null;
	const initialTimeSeconds = parseTimestampSeconds(url.searchParams.get('t'));
	const initialPlaylistId = url.searchParams.get('playlistId') ? parseInt(url.searchParams.get('playlistId')!, 10) : null;
	const initialArtist = url.searchParams.get('artist') || null;
	const initialView = url.searchParams.get('view') === 'playlists' || initialPlaylistId
		? 'playlists'
		: (url.searchParams.get('view') === 'artists' || initialArtist ? 'artists' : 'albums');

	const userId = locals.user?.id || 1;

	// Fetch all albums
	const rawAlbums = getAlbums();

	// Fetch all tracks with album details (omitting bulky lyrics_text and server-side file_path)
	const allTracks = db.prepare(`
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
			t.needs_attention,
			t.manually_checked,
			t.is_missing,
			t.cover_url,
			a.title as album_title,
			a.artist as album_artist,
			COALESCE(t.cover_url, a.cover_url) as album_cover_url,
			a.release_year as album_year
		FROM tracks t
		JOIN albums a ON a.id = t.album_id
		ORDER BY a.artist COLLATE NOCASE ASC, a.release_year ASC, a.title COLLATE NOCASE ASC, t.disc_number ASC, t.track_number ASC
	`).all() as Track[];

	// Group tracks by album_id
	const tracksByAlbum = new Map<number, Track[]>();
	for (const tr of allTracks) {
		const existing = tracksByAlbum.get(tr.album_id) || [];
		existing.push(tr);
		tracksByAlbum.set(tr.album_id, existing);
	}

	const allPlayerAlbums: PlayerAlbum[] = rawAlbums.map((alb) => ({
		...alb,
		tracks: tracksByAlbum.get(alb.id) || []
	}));

	const albums: PlayerAlbum[] = allPlayerAlbums.filter((alb) => !isSinglesAlbum(alb));
	const singles: Track[] = allPlayerAlbums
		.filter((alb) => isSinglesAlbum(alb))
		.flatMap((alb) => alb.tracks)
		.sort((a, b) =>
			(a.artist || a.album_artist || '').localeCompare(b.artist || b.album_artist || '', undefined, {
				sensitivity: 'base'
			}) || a.title.localeCompare(b.title, undefined, { sensitivity: 'base' })
		);

	// Fetch user's playlists
	const rawPlaylists = getUserPlaylists(userId);

	// Fetch all tracks for these playlists
	const allPlaylistTracks = db.prepare(`
		SELECT 
			pt.playlist_id,
			pt.track_order,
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
			t.needs_attention,
			t.manually_checked,
			t.is_missing,
			t.cover_url,
			a.title as album_title,
			a.artist as album_artist,
			COALESCE(t.cover_url, a.cover_url) as album_cover_url,
			a.release_year as album_year
		FROM playlist_tracks pt
		JOIN tracks t ON pt.track_id = t.id
		JOIN albums a ON t.album_id = a.id
		ORDER BY pt.playlist_id ASC, pt.track_order ASC
	`).all() as Array<Track & { playlist_id: number; track_order: number }>;

	const tracksByPlaylist = new Map<number, Track[]>();
	for (const ptr of allPlaylistTracks) {
		const list = tracksByPlaylist.get(ptr.playlist_id) || [];
		list.push(ptr);
		tracksByPlaylist.set(ptr.playlist_id, list);
	}

	const playlists: PlayerPlaylist[] = rawPlaylists.map((pl) => ({
		...pl,
		tracks: tracksByPlaylist.get(pl.id) || []
	}));

	// Aggregate artists and their discography / singles / songs
	const artistsMap = new Map<string, {
		name: string;
		albumIds: Set<number>;
		cover_url: string | null;
		albums: PlayerAlbum[];
		singles: Track[];
		tracks: Track[];
	}>();

	for (const alb of allPlayerAlbums) {
		const isSinglesContainer = isSinglesAlbum(alb);
		const albArtist = alb.artist?.trim() || 'Unknown Artist';
		const key = albArtist.toLowerCase();
		let entry = artistsMap.get(key);
		if (!entry) {
			entry = {
				name: albArtist,
				albumIds: new Set<number>(),
				cover_url: alb.cover_url || alb.tracks.find((t) => t.cover_url)?.cover_url || null,
				albums: [],
				singles: [],
				tracks: []
			};
			artistsMap.set(key, entry);
		}
		if (!isSinglesContainer && !entry.albumIds.has(alb.id)) {
			entry.albumIds.add(alb.id);
			entry.albums.push(alb);
			if (!entry.cover_url && alb.cover_url) {
				entry.cover_url = alb.cover_url;
			}
		}
		for (const tr of alb.tracks) {
			entry.tracks.push(tr);
			if (isSinglesContainer) {
				entry.singles.push(tr);
				if (!entry.cover_url && tr.cover_url) {
					entry.cover_url = tr.cover_url;
				}
			}
		}
	}

	// Query cached artist metadata
	const rawMeta = db.prepare('SELECT name, disambiguation, biography, musicbrainz_id, lastfm_url, image_url, image_disk_path, updated_at FROM artist_metadata').all() as Array<{
		name: string;
		disambiguation?: string | null;
		biography?: string | null;
		musicbrainz_id?: string | null;
		lastfm_url?: string | null;
		image_url?: string | null;
		image_disk_path?: string | null;
		updated_at?: string | null;
	}>;
	const metaMap = new Map<string, typeof rawMeta[0]>();
	for (const m of rawMeta) {
		metaMap.set(m.name.toLowerCase(), m);
	}

	const artists: PlayerArtist[] = Array.from(artistsMap.values())
		.map((a) => {
			const m = metaMap.get(a.name.toLowerCase());
			const isGeneric = isGenericArtist(a.name);
			const cacheBust = m?.updated_at ? `v2_${new Date(m.updated_at).getTime()}` : 'v2';
			return {
				name: a.name,
				album_count: a.albums.length,
				song_count: a.tracks.length,
				cover_url: a.cover_url,
				avatar_url: isGeneric ? null : `/api/artists/${encodeURIComponent(a.name)}/avatar?v=${cacheBust}`,
				image_url: m?.image_url || null,
				disambiguation: m?.disambiguation || null,
				biography: m?.biography || null,
				musicbrainz_id: m?.musicbrainz_id || null,
				lastfm_url: m?.lastfm_url || null,
				albums: a.albums,
				singles: a.singles,
				tracks: a.tracks
			};
		})
		.sort((a, b) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base' }));

	// Fetch user's liked tracks & albums (shared with Subsonic starred_items)
	const starredRows = db
		.prepare(
			`SELECT item_type, item_id FROM starred_items WHERE user_id = ? AND item_type IN ('track', 'album') ORDER BY created_at DESC, id DESC`
		)
		.all(userId) as Array<{ item_type: string; item_id: number }>;

	const likedTrackIds: number[] = [];
	const likedAlbumIds: number[] = [];
	for (const r of starredRows) {
		if (r.item_type === 'track') likedTrackIds.push(r.item_id);
		else if (r.item_type === 'album') likedAlbumIds.push(r.item_id);
	}

	return {
		albums,
		singles,
		playlists,
		artists,
		likedTrackIds,
		likedAlbumIds,
		initialAlbumId,
		initialTrackId,
		initialTimeSeconds,
		initialPlaylistId,
		initialArtist,
		initialView
	};
};
