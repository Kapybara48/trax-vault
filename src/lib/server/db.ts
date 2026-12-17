import Database from 'better-sqlite3';
import path from 'node:path';
import fs from 'node:fs';
import {
	APP_NAME,
	APP_VERSION,
	CURRENT_SCHEMA_VERSION,
	MIN_COMPATIBLE_VERSION,
	MIN_COMPATIBLE_SCHEMA_VERSION
} from '$lib/version.js';
import {
	ALL_PERMISSIONS,
	EMPTY_PERMISSIONS,
	parsePermissions,
	type CustomRole,
	type RolePermissions
} from '$lib/permissions.js';
import type {
	Album,
	Track,
	CollectionStats,
	AudioFormat,
	QualityRating,
	CensorshipStatus,
	LyricsStatus,
	FixerRules,
	SearchFilters,
	Playlist,
	InternetRadioStation,
	ScannedTrack,
	ArtistMetadata
} from '$lib/types/index.js';
import { parseSearchQuery } from '$lib/search.js';
import { stripLrcMetadataHeaders, normalizeString, computeStringSimilarity } from '$lib/utils.js';

/**
 * Version Lifecycle & Migration Engine
 * Implements N-1 Stepping Stone Upgrade Policy:
 * - v1.6: Legacy database (trackvault.db)
 * - v1.7: Bridge release: auto-migrates trackvault.db to traxvault.db with safety backup
 * - v2.0: Requires v1.7+ (schema >= 170). Direct upgrade from v1.6 is rejected.
 */
function prepareDatabase(): { dbPath: string; migratedFromLegacy: boolean } {
	const baseDir = process.env.DATA_DIR || './data';
	const newDbPath = path.resolve(baseDir, 'traxvault.db');
	const legacyDbPath = path.resolve(baseDir, 'trackvault.db');

	if (!fs.existsSync(baseDir)) {
		fs.mkdirSync(baseDir, { recursive: true });
	}

	// 1. If traxvault.db exists, it is the primary database
	if (fs.existsSync(newDbPath)) {
		return { dbPath: newDbPath, migratedFromLegacy: false };
	}

	// 2. If legacy trackvault.db exists, check version compatibility
	if (fs.existsSync(legacyDbPath)) {
		// Stepping Stone Policy Check:
		// If MIN_COMPATIBLE_SCHEMA_VERSION is greater than 160 (e.g. in v2.0+),
		// direct upgrade from v1.6 is strictly prohibited!
		if (MIN_COMPATIBLE_SCHEMA_VERSION > 160) {
			const fatalMsg =
				`\n====================================================================\n` +
				`[FATAL ERROR] Incompatible database detected!\n` +
				`Found legacy 'trackvault.db' (v1.6).\n` +
				`${APP_NAME} v${APP_VERSION} requires an existing database from at least v${MIN_COMPATIBLE_VERSION}.\n` +
				`Direct upgrades from v1.6 to v${APP_VERSION} are not supported to prevent data corruption.\n\n` +
				`PLEASE FOLLOW THIS STEPPING-STONE UPGRADE:\n` +
				`1. Upgrade to Trax Vault v1.7 first so it can migrate your database.\n` +
				`2. Then upgrade to Trax Vault v${APP_VERSION}.\n` +
				`====================================================================\n`;
			console.error(fatalMsg);
			throw new Error(fatalMsg);
		}

		// Backward-compatible v1.6 -> v1.7 Migration Bridge:
		console.log(`[Migration] Detected legacy v1.6 database (${legacyDbPath}).`);
		console.log(`[Migration] Starting automatic upgrade to v1.7 (${newDbPath})...`);

		try {
			// Step A: Checkpoint and flush WAL to ensure main database file is complete
			try {
				const tempLegacyDb = new Database(legacyDbPath);
				tempLegacyDb.pragma('wal_checkpoint(TRUNCATE)');
				tempLegacyDb.close();
			} catch (walErr) {
				console.warn('[Migration] Notice during legacy WAL checkpoint:', walErr);
			}

			// Step B: Copy trackvault.db to traxvault.db
			fs.copyFileSync(legacyDbPath, newDbPath);

			// Step C: Safely archive legacy database files as .bak
			const timestamp = new Date().toISOString().replace(/[:.]/g, '-');
			const backupLegacyDb = path.resolve(baseDir, `trackvault.db.v1.6.${timestamp}.bak`);
			fs.renameSync(legacyDbPath, backupLegacyDb);

			// Also archive any remaining -wal or -shm if they exist
			const legacyWal = `${legacyDbPath}-wal`;
			const legacyShm = `${legacyDbPath}-shm`;
			if (fs.existsSync(legacyWal)) {
				fs.renameSync(legacyWal, `${backupLegacyDb}-wal`);
			}
			if (fs.existsSync(legacyShm)) {
				fs.renameSync(legacyShm, `${backupLegacyDb}-shm`);
			}

			console.log(
				`[Migration] Successfully migrated database to ${newDbPath}!\n` +
				`[Migration] Safety backup saved at ${backupLegacyDb}`
			);

			return { dbPath: newDbPath, migratedFromLegacy: true };
		} catch (migErr: any) {
			console.error('[Migration Error] Failed to migrate legacy database:', migErr);
			throw new Error(`Failed to migrate legacy trackvault.db: ${migErr.message}`);
		}
	}

	// 3. Fresh installation: create traxvault.db
	return { dbPath: newDbPath, migratedFromLegacy: false };
}

const { dbPath: DB_PATH, migratedFromLegacy } = prepareDatabase();

export const db = new Database(DB_PATH);

// Configure SQLite for high performance and integrity
db.pragma('journal_mode = WAL');
db.pragma('foreign_keys = ON');
db.pragma('synchronous = NORMAL');

// Initialize schema
db.exec(`
	CREATE TABLE IF NOT EXISTS albums (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		musicbrainz_id TEXT,
		title TEXT NOT NULL,
		artist TEXT NOT NULL,
		release_year INTEGER,
		genre TEXT,
		cover_url TEXT,
		media_type TEXT,
		notes TEXT,
		fixer_rules TEXT,
		created_at TEXT NOT NULL DEFAULT (datetime('now')),
		updated_at TEXT NOT NULL DEFAULT (datetime('now'))
	);

	CREATE TABLE IF NOT EXISTS tracks (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		album_id INTEGER NOT NULL REFERENCES albums(id) ON DELETE CASCADE,
		disc_number INTEGER NOT NULL DEFAULT 1,
		track_number INTEGER NOT NULL,
		title TEXT NOT NULL,
		artist TEXT,
		duration_ms INTEGER,
		format TEXT NOT NULL DEFAULT 'FLAC',
		bitrate_kbps INTEGER,
		sample_rate INTEGER,
		bits_per_sample INTEGER,
		quality_rating TEXT NOT NULL DEFAULT 'good',
		censorship TEXT NOT NULL DEFAULT 'explicit',
		lyrics TEXT NOT NULL DEFAULT 'none',
		needs_attention INTEGER NOT NULL DEFAULT 0,
		manually_checked INTEGER NOT NULL DEFAULT 0,
		play_count INTEGER NOT NULL DEFAULT 0,
		last_played_at TEXT,
		notes TEXT,
		file_path TEXT,
		lyrics_text TEXT,
		created_at TEXT NOT NULL DEFAULT (datetime('now')),
		updated_at TEXT NOT NULL DEFAULT (datetime('now'))
	);

	CREATE TABLE IF NOT EXISTS users (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		username TEXT UNIQUE NOT NULL,
		password_hash TEXT NOT NULL,
		salt TEXT NOT NULL,
		subsonic_secret TEXT,
		role TEXT NOT NULL DEFAULT 'admin',
		created_at TEXT NOT NULL DEFAULT (datetime('now')),
		updated_at TEXT NOT NULL DEFAULT (datetime('now'))
	);

	CREATE TABLE IF NOT EXISTS sessions (
		id TEXT PRIMARY KEY,
		user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
		expires_at TEXT NOT NULL,
		created_at TEXT NOT NULL DEFAULT (datetime('now'))
	);

	CREATE TABLE IF NOT EXISTS starred_items (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
		item_type TEXT NOT NULL,
		item_id INTEGER NOT NULL,
		created_at TEXT NOT NULL DEFAULT (datetime('now')),
		UNIQUE(user_id, item_type, item_id)
	);

	CREATE TABLE IF NOT EXISTS playlists (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
		name TEXT NOT NULL,
		comment TEXT,
		is_public INTEGER NOT NULL DEFAULT 0,
		created_at TEXT NOT NULL DEFAULT (datetime('now')),
		updated_at TEXT NOT NULL DEFAULT (datetime('now'))
	);

	CREATE TABLE IF NOT EXISTS playlist_tracks (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		playlist_id INTEGER NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
		track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
		track_order INTEGER NOT NULL,
		created_at TEXT NOT NULL DEFAULT (datetime('now'))
	);

	CREATE INDEX IF NOT EXISTS idx_tracks_album_id ON tracks(album_id);
	CREATE INDEX IF NOT EXISTS idx_tracks_format ON tracks(format);
	CREATE INDEX IF NOT EXISTS idx_tracks_censorship ON tracks(censorship);
	CREATE INDEX IF NOT EXISTS idx_tracks_lyrics ON tracks(lyrics);
	CREATE INDEX IF NOT EXISTS idx_tracks_needs_attention ON tracks(needs_attention);
	CREATE INDEX IF NOT EXISTS idx_albums_artist ON albums(artist);
	CREATE INDEX IF NOT EXISTS idx_sessions_user_id ON sessions(user_id);
	CREATE INDEX IF NOT EXISTS idx_starred_user ON starred_items(user_id);
	CREATE INDEX IF NOT EXISTS idx_starred_item ON starred_items(item_type, item_id);
	CREATE INDEX IF NOT EXISTS idx_playlists_user ON playlists(user_id);
	CREATE INDEX IF NOT EXISTS idx_playlist_tracks ON playlist_tracks(playlist_id);

	CREATE TABLE IF NOT EXISTS play_queues (
		user_id INTEGER PRIMARY KEY,
		current_track_id INTEGER,
		position INTEGER NOT NULL DEFAULT 0,
		track_ids TEXT NOT NULL DEFAULT '[]',
		changed_at TEXT NOT NULL DEFAULT (datetime('now'))
	);

	CREATE TABLE IF NOT EXISTS system_metadata (
		key TEXT PRIMARY KEY,
		value TEXT NOT NULL,
		updated_at TEXT NOT NULL DEFAULT (datetime('now'))
	);

	CREATE TABLE IF NOT EXISTS music_requests (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		user_id INTEGER NOT NULL,
		username TEXT NOT NULL,
		request_type TEXT NOT NULL DEFAULT 'song',
		title TEXT NOT NULL,
		artist TEXT NOT NULL DEFAULT '',
		url TEXT,
		notes TEXT,
		status TEXT NOT NULL DEFAULT 'pending',
		admin_note TEXT,
		created_at TEXT NOT NULL DEFAULT (datetime('now')),
		updated_at TEXT NOT NULL DEFAULT (datetime('now')),
		FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
	);

	CREATE INDEX IF NOT EXISTS idx_music_requests_status ON music_requests(status, created_at DESC);

	CREATE TABLE IF NOT EXISTS custom_roles (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		name TEXT NOT NULL UNIQUE,
		description TEXT NOT NULL DEFAULT '',
		permissions TEXT NOT NULL DEFAULT '{}',
		created_at TEXT NOT NULL DEFAULT (datetime('now')),
		updated_at TEXT NOT NULL DEFAULT (datetime('now'))
	);
`);

// Idempotent column migrations for existing databases
function columnExists(table: string, column: string): boolean {
	const columns = db.prepare(`PRAGMA table_info(${table})`).all() as Array<{ name: string }>;
	return columns.some((c) => c.name === column);
}

if (!columnExists('albums', 'fixer_rules')) {
	db.exec(`ALTER TABLE albums ADD COLUMN fixer_rules TEXT;`);
}

if (!columnExists('tracks', 'manually_checked')) {
	db.exec(`ALTER TABLE tracks ADD COLUMN manually_checked INTEGER NOT NULL DEFAULT 0;`);
}

if (!columnExists('tracks', 'file_path')) {
	db.exec(`ALTER TABLE tracks ADD COLUMN file_path TEXT;`);
}

if (!columnExists('tracks', 'lyrics_text')) {
	db.exec(`ALTER TABLE tracks ADD COLUMN lyrics_text TEXT;`);
}

if (!columnExists('tracks', 'bitrate_kbps')) {
	db.exec(`ALTER TABLE tracks ADD COLUMN bitrate_kbps INTEGER;`);
}

if (!columnExists('tracks', 'sample_rate')) {
	db.exec(`ALTER TABLE tracks ADD COLUMN sample_rate INTEGER;`);
}

if (!columnExists('tracks', 'bits_per_sample')) {
	db.exec(`ALTER TABLE tracks ADD COLUMN bits_per_sample INTEGER;`);
}

if (!columnExists('tracks', 'play_count')) {
	db.exec(`ALTER TABLE tracks ADD COLUMN play_count INTEGER NOT NULL DEFAULT 0;`);
}

if (!columnExists('tracks', 'last_played_at')) {
	db.exec(`ALTER TABLE tracks ADD COLUMN last_played_at TEXT;`);
}

if (!columnExists('users', 'subsonic_secret')) {
	db.exec(`ALTER TABLE users ADD COLUMN subsonic_secret TEXT;`);
}

if (!columnExists('users', 'is_owner')) {
	db.exec(`ALTER TABLE users ADD COLUMN is_owner INTEGER NOT NULL DEFAULT 0;`);
}

if (!columnExists('users', 'custom_role_id')) {
	db.exec(`ALTER TABLE users ADD COLUMN custom_role_id INTEGER;`);
}

if (!columnExists('custom_roles', 'system_key')) {
	db.exec(`ALTER TABLE custom_roles ADD COLUMN system_key TEXT;`);
}

// Seed default built-in 'Admin' and 'User' roles if missing
{
	const existingAdminRole = db.prepare(`SELECT id FROM custom_roles WHERE system_key = 'admin' LIMIT 1`).get();
	if (!existingAdminRole) {
		db.prepare(
			`INSERT OR IGNORE INTO custom_roles (name, description, permissions, system_key) VALUES (?, ?, ?, ?)`
		).run('Admin', 'Default administrator role', JSON.stringify(ALL_PERMISSIONS), 'admin');
		db.prepare(`UPDATE custom_roles SET system_key = 'admin' WHERE lower(name) = 'admin' AND system_key IS NULL`).run();
	}

	const existingUserRole = db.prepare(`SELECT id FROM custom_roles WHERE system_key = 'user' LIMIT 1`).get();
	if (!existingUserRole) {
		db.prepare(
			`INSERT OR IGNORE INTO custom_roles (name, description, permissions, system_key) VALUES (?, ?, ?, ?)`
		).run('User', 'Default user role', JSON.stringify(EMPTY_PERMISSIONS), 'user');
		db.prepare(`UPDATE custom_roles SET system_key = 'user' WHERE lower(name) = 'user' AND system_key IS NULL`).run();
	}
}

// Ensure the first admin user is marked as Owner if no owner exists yet
{
	const ownerRow = db.prepare(`SELECT id FROM users WHERE is_owner = 1 LIMIT 1`).get();
	if (!ownerRow) {
		const firstAdmin = db
			.prepare(`SELECT id FROM users WHERE role = 'admin' ORDER BY id ASC LIMIT 1`)
			.get() as { id: number } | undefined;
		if (firstAdmin) {
			db.prepare(`UPDATE users SET is_owner = 1 WHERE id = ?`).run(firstAdmin.id);
		}
	}
}

if (!columnExists('tracks', 'is_missing')) {
	db.exec(`ALTER TABLE tracks ADD COLUMN is_missing INTEGER NOT NULL DEFAULT 0;`);
}

if (!columnExists('tracks', 'cover_url')) {
	db.exec(`ALTER TABLE tracks ADD COLUMN cover_url TEXT;`);
}

if (!columnExists('albums', 'is_singles_container')) {
	db.exec(`ALTER TABLE albums ADD COLUMN is_singles_container INTEGER NOT NULL DEFAULT 0;`);
}
db.exec(`UPDATE albums SET is_singles_container = 1 WHERE LOWER(TRIM(title)) = 'singles' AND is_singles_container = 0;`);

/**
 * Ensures any album whose tracks live in `<musicDir>/<Artist>/Singles/` has its
 * container artist set to `<Artist>` (and merges duplicate Singles containers for
 * the same artist into one), so collab/featuring tags never create a second artist.
 */
export function healSinglesContainerArtists(): void {
	try {
		const musicDirName = path.basename(path.resolve(process.env.MUSIC_DIR || '/music')).trim().toLowerCase();
		const rows = db
			.prepare(`
				SELECT t.album_id, t.file_path, a.title as album_title, a.artist as album_artist, a.is_singles_container
				FROM tracks t
				JOIN albums a ON a.id = t.album_id
				WHERE t.file_path IS NOT NULL AND t.file_path != ''
			`)
			.all() as Array<{
			album_id: number;
			file_path: string;
			album_title: string;
			album_artist: string;
			is_singles_container: number;
		}>;

		// Group tracks by album_id and check if all of an album's tracks live in `<Artist>/Singles/`
		const byAlbum = new Map<
			number,
			{ title: string; artist: string; isSingles: boolean; owners: Set<string>; total: number; inSingles: number }
		>();
		for (const r of rows) {
			let entry = byAlbum.get(r.album_id);
			if (!entry) {
				entry = {
					title: r.album_title,
					artist: r.album_artist,
					isSingles: r.is_singles_container === 1 || r.album_title.trim().toLowerCase() === 'singles',
					owners: new Set<string>(),
					total: 0,
					inSingles: 0
				};
				byAlbum.set(r.album_id, entry);
			}
			entry.total++;
			const normalizedFp = r.file_path.replace(/\\/g, '/');
			const dir = path.posix.dirname(normalizedFp);
			const dirBase = path.posix.basename(dir).trim().toLowerCase();
			if (dirBase === 'singles') {
				const parentDir = path.posix.dirname(dir);
				const parentName = path.posix.basename(parentDir).trim();
				if (
					parentName &&
					parentName !== '.' &&
					parentName !== '/' &&
					parentName.toLowerCase() !== musicDirName &&
					parentName.toLowerCase() !== 'music'
				) {
					entry.inSingles++;
					entry.owners.add(parentName);
				}
			}
		}

		const tx = db.transaction(() => {
			for (const [albumId, info] of byAlbum.entries()) {
				// Only heal if every track of this album is in the same `<Artist>/Singles/` folder
				if (info.inSingles === 0 || info.inSingles !== info.total || info.owners.size !== 1) continue;
				const ownerArtist = Array.from(info.owners)[0];
				const needsFix =
					!info.isSingles ||
					info.title.trim().toLowerCase() !== 'singles' ||
					info.artist.trim().toLowerCase() !== ownerArtist.toLowerCase();
				if (!needsFix) continue;

				// Check if a Singles container already exists for `ownerArtist`
				const existingTarget = db
					.prepare(
						`SELECT id FROM albums WHERE (is_singles_container = 1 OR LOWER(TRIM(title)) = 'singles') AND LOWER(TRIM(artist)) = LOWER(?) AND id != ? LIMIT 1`
					)
					.get(ownerArtist, albumId) as { id: number } | undefined;

				if (existingTarget) {
					db.prepare(`UPDATE tracks SET album_id = ? WHERE album_id = ?`).run(existingTarget.id, albumId);
					db.prepare(`DELETE FROM albums WHERE id = ?`).run(albumId);
				} else {
					db.prepare(`UPDATE albums SET title = 'Singles', artist = ?, is_singles_container = 1 WHERE id = ?`).run(
						ownerArtist,
						albumId
					);
				}
			}
		});
		tx();
	} catch (err) {
		console.warn('[DB] healSinglesContainerArtists failed:', err);
	}
}

healSinglesContainerArtists();

db.exec(`
	CREATE TABLE IF NOT EXISTS internet_radio_stations (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		name TEXT NOT NULL,
		stream_url TEXT NOT NULL,
		home_page_url TEXT,
		created_at DATETIME DEFAULT CURRENT_TIMESTAMP
	);

	CREATE TABLE IF NOT EXISTS artist_metadata (
		id TEXT PRIMARY KEY,
		name TEXT NOT NULL UNIQUE,
		musicbrainz_id TEXT,
		disambiguation TEXT,
		biography TEXT,
		image_url TEXT,
		image_disk_path TEXT,
		lastfm_url TEXT,
		similar_artists TEXT,
		updated_at TEXT NOT NULL DEFAULT (datetime('now'))
	);
`);

db.exec(`CREATE INDEX IF NOT EXISTS idx_artist_metadata_name ON artist_metadata(name COLLATE NOCASE);`);

db.exec(`CREATE INDEX IF NOT EXISTS idx_tracks_manually_checked ON tracks(manually_checked);`);
db.exec(`CREATE INDEX IF NOT EXISTS idx_tracks_is_missing ON tracks(album_id, is_missing);`);

// User listening statistics tables (per-user playback history & fast per-song aggregates)
db.exec(`
	CREATE TABLE IF NOT EXISTS listening_events (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
		track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
		album_id INTEGER,
		artist TEXT,
		genre TEXT,
		format TEXT,
		quality_rating TEXT,
		listened_ms INTEGER NOT NULL,
		track_duration_ms INTEGER,
		completed INTEGER NOT NULL DEFAULT 0,
		counted_play INTEGER NOT NULL DEFAULT 0,
		skipped INTEGER NOT NULL DEFAULT 0,
		source TEXT NOT NULL DEFAULT 'web',
		played_at TEXT NOT NULL DEFAULT (datetime('now'))
	);

	CREATE TABLE IF NOT EXISTS user_track_stats (
		user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
		track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
		total_listened_ms INTEGER NOT NULL DEFAULT 0,
		play_count INTEGER NOT NULL DEFAULT 0,
		completed_count INTEGER NOT NULL DEFAULT 0,
		skip_count INTEGER NOT NULL DEFAULT 0,
		last_played_at TEXT,
		PRIMARY KEY (user_id, track_id)
	);
`);
db.exec(`CREATE INDEX IF NOT EXISTS idx_listening_events_user_date ON listening_events(user_id, played_at);`);
db.exec(`CREATE INDEX IF NOT EXISTS idx_listening_events_user_track ON listening_events(user_id, track_id);`);
db.exec(`CREATE INDEX IF NOT EXISTS idx_listening_events_played_at ON listening_events(played_at);`);
db.exec(`CREATE INDEX IF NOT EXISTS idx_user_track_stats_user_time ON user_track_stats(user_id, total_listened_ms DESC);`);

// Self-heal tracks with no physical file path so they are correctly marked as missing
db.exec(`
	UPDATE tracks
	SET is_missing = 1,
	    notes = COALESCE(notes, '[Missing Song] Missing from local album on disk')
	WHERE file_path IS NULL AND is_missing = 0;
`);

// System version tracking & user_version stamping
try {
	const currentDbVersion = db.pragma('user_version', { simple: true }) as number;
	if (currentDbVersion < CURRENT_SCHEMA_VERSION) {
		db.pragma(`user_version = ${CURRENT_SCHEMA_VERSION}`);
	}

	const upsertMetadata = db.prepare(`
		INSERT INTO system_metadata (key, value, updated_at) 
		VALUES (?, ?, datetime('now')) 
		ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = datetime('now')
	`);

	upsertMetadata.run('app_version', APP_VERSION);
	upsertMetadata.run('schema_version', CURRENT_SCHEMA_VERSION.toString());
	upsertMetadata.run('min_compatible_version', MIN_COMPATIBLE_VERSION);

	if (migratedFromLegacy) {
		upsertMetadata.run('migrated_from', '1.6.0');
		upsertMetadata.run('migrated_at', new Date().toISOString());
	}
} catch (metaErr) {
	console.warn('[DB] Metadata version stamp notice:', metaErr);
}

export function getSystemMetadata(): Record<string, string> {
	try {
		const rows = db.prepare('SELECT key, value FROM system_metadata').all() as Array<{ key: string; value: string }>;
		const metadata: Record<string, string> = {};
		for (const row of rows) {
			metadata[row.key] = row.value;
		}
		return metadata;
	} catch {
		return {};
	}
}

// Backfill missing file_path for existing imported tracks
try {
	const nullTracks = db.prepare(`
		SELECT t.id, t.notes as track_notes, a.notes as album_notes 
		FROM tracks t 
		JOIN albums a ON t.album_id = a.id 
		WHERE t.file_path IS NULL
	`).all() as Array<{ id: number; track_notes: string | null; album_notes: string | null }>;

	if (nullTracks.length > 0) {
		const updateTrackPath = db.prepare(`UPDATE tracks SET file_path = ? WHERE id = ?`);
		const musicDir = process.env.MUSIC_DIR ? path.resolve(process.env.MUSIC_DIR) : path.resolve('./music');

		for (const tr of nullTracks) {
			if (!tr.track_notes || !tr.album_notes) continue;
			if (!tr.track_notes.startsWith('Imported from: ') || !tr.album_notes.startsWith('Imported from local library folder: ')) continue;

			const filename = tr.track_notes.replace('Imported from: ', '').trim();
			const folderPath = tr.album_notes.replace('Imported from local library folder: ', '').trim();

			// Test candidate paths on host/container
			const candidates = [
				path.join(folderPath, filename),
				path.join(musicDir, folderPath.replace(/^\/music\/?/, ''), filename),
				path.join(musicDir, filename)
			];

			for (const cand of candidates) {
				if (fs.existsSync(cand)) {
					updateTrackPath.run(cand, tr.id);
					break;
				}
			}
		}
	}
} catch (err) {
	console.warn('Track path backfill notice:', err);
}

// Sanitize existing tracks.lyrics_text by removing legacy metadata headers
try {
	const tracksWithHeaders = db.prepare(`
		SELECT id, lyrics_text FROM tracks 
		WHERE lyrics_text LIKE '[ti:%' 
		   OR lyrics_text LIKE '[ar:%' 
		   OR lyrics_text LIKE '[al:%' 
		   OR lyrics_text LIKE '[by:%' 
		   OR lyrics_text LIKE '[length:%'
		   OR lyrics_text LIKE '[au:%'
	`).all() as Array<{ id: number; lyrics_text: string }>;

	if (tracksWithHeaders.length > 0) {
		const updateTrackLyrics = db.prepare(`UPDATE tracks SET lyrics_text = ? WHERE id = ?`);
		const tx = db.transaction((rows: Array<{ id: number; lyrics_text: string }>) => {
			for (const row of rows) {
				const cleaned = stripLrcMetadataHeaders(row.lyrics_text);
				updateTrackLyrics.run(cleaned, row.id);
			}
		});
		tx(tracksWithHeaders);
		console.log(`[Trax Vault] Sanitized legacy LRC headers for ${tracksWithHeaders.length} track(s).`);
	}
} catch (err) {
	console.warn('LRC header cleanup notice:', err);
}

export const DEFAULT_FIXER_RULES: Required<FixerRules> = {
	flag_bad_quality: true,
	flag_needs_upgrade: true,
	flag_acceptable_quality: false,
	flag_good_quality: false,
	flag_lossy: false,
	flag_mp3: false,
	flag_mp3_320: false,
	flag_mp3_v0: false,
	flag_mp3_192: false,
	flag_mp3_128: false,
	flag_aac_256: false,
	flag_ogg: false,
	flag_other_format: false,
	flag_wav_aiff: false,
	min_bitrate_kbps: 0,
	flag_censored: true,
	flag_clean: false,
	flag_unknown_censorship: false,
	flag_missing_lyrics: true,
	flag_unsynced_lyrics: true,
	flag_plain_lyrics: false,
	flag_censored_lyrics: true,
	flag_missing_tracks: true,
	ignore_manually_checked: false
};

export function normalizeFixerRules(raw?: Partial<FixerRules> | null): Required<FixerRules> {
	return {
		flag_bad_quality: raw?.flag_bad_quality ?? DEFAULT_FIXER_RULES.flag_bad_quality,
		flag_needs_upgrade: raw?.flag_needs_upgrade ?? DEFAULT_FIXER_RULES.flag_needs_upgrade,
		flag_acceptable_quality: raw?.flag_acceptable_quality ?? DEFAULT_FIXER_RULES.flag_acceptable_quality,
		flag_good_quality: raw?.flag_good_quality ?? DEFAULT_FIXER_RULES.flag_good_quality,
		flag_lossy: raw?.flag_lossy ?? DEFAULT_FIXER_RULES.flag_lossy,
		flag_mp3: raw?.flag_mp3 ?? DEFAULT_FIXER_RULES.flag_mp3,
		flag_mp3_320: raw?.flag_mp3_320 ?? DEFAULT_FIXER_RULES.flag_mp3_320,
		flag_mp3_v0: raw?.flag_mp3_v0 ?? DEFAULT_FIXER_RULES.flag_mp3_v0,
		flag_mp3_192: raw?.flag_mp3_192 ?? DEFAULT_FIXER_RULES.flag_mp3_192,
		flag_mp3_128: raw?.flag_mp3_128 ?? DEFAULT_FIXER_RULES.flag_mp3_128,
		flag_aac_256: raw?.flag_aac_256 ?? DEFAULT_FIXER_RULES.flag_aac_256,
		flag_ogg: raw?.flag_ogg ?? DEFAULT_FIXER_RULES.flag_ogg,
		flag_other_format: raw?.flag_other_format ?? DEFAULT_FIXER_RULES.flag_other_format,
		flag_wav_aiff: raw?.flag_wav_aiff ?? DEFAULT_FIXER_RULES.flag_wav_aiff,
		min_bitrate_kbps: Math.max(0, Number(raw?.min_bitrate_kbps) || 0),
		flag_censored: raw?.flag_censored ?? DEFAULT_FIXER_RULES.flag_censored,
		flag_clean: raw?.flag_clean ?? DEFAULT_FIXER_RULES.flag_clean,
		flag_unknown_censorship: raw?.flag_unknown_censorship ?? DEFAULT_FIXER_RULES.flag_unknown_censorship,
		flag_missing_lyrics: raw?.flag_missing_lyrics ?? DEFAULT_FIXER_RULES.flag_missing_lyrics,
		flag_unsynced_lyrics: raw?.flag_unsynced_lyrics ?? DEFAULT_FIXER_RULES.flag_unsynced_lyrics,
		flag_plain_lyrics: raw?.flag_plain_lyrics ?? DEFAULT_FIXER_RULES.flag_plain_lyrics,
		flag_censored_lyrics: raw?.flag_censored_lyrics ?? DEFAULT_FIXER_RULES.flag_censored_lyrics,
		flag_missing_tracks: raw?.flag_missing_tracks ?? DEFAULT_FIXER_RULES.flag_missing_tracks,
		ignore_manually_checked: raw?.ignore_manually_checked ?? DEFAULT_FIXER_RULES.ignore_manually_checked
	};
}

let cachedGlobalFixerRules: Required<FixerRules> | null = null;

export function getGlobalFixerRules(): Required<FixerRules> {
	if (cachedGlobalFixerRules) {
		return { ...cachedGlobalFixerRules };
	}
	try {
		const row = db.prepare("SELECT value FROM system_metadata WHERE key = 'global_fixer_rules'").get() as { value: string } | undefined;
		if (row?.value) {
			cachedGlobalFixerRules = normalizeFixerRules(JSON.parse(row.value));
			return { ...cachedGlobalFixerRules };
		}

		// One-time migration from any existing album custom fixer_rules if present
		const albRow = db.prepare('SELECT fixer_rules FROM albums WHERE fixer_rules IS NOT NULL LIMIT 1').get() as { fixer_rules?: string } | undefined;
		if (albRow?.fixer_rules) {
			cachedGlobalFixerRules = normalizeFixerRules(JSON.parse(albRow.fixer_rules));
			db.prepare("INSERT OR REPLACE INTO system_metadata (key, value) VALUES ('global_fixer_rules', ?)").run(
				JSON.stringify(cachedGlobalFixerRules)
			);
			return { ...cachedGlobalFixerRules };
		}
	} catch {}

	cachedGlobalFixerRules = { ...DEFAULT_FIXER_RULES };
	return { ...cachedGlobalFixerRules };
}

/**
 * Helper to determine if a track needs attention according to global fixer rules
 */
export function computeNeedsAttention(
	quality: QualityRating,
	censorship: CensorshipStatus,
	lyrics: LyricsStatus,
	format: AudioFormat = 'FLAC',
	rules?: FixerRules | null,
	isMissing: number = 0,
	bitrateKbps?: number | null,
	manuallyChecked: number = 0
): number {
	const r = rules ? normalizeFixerRules(rules) : getGlobalFixerRules();

	// If user configured manually checked tracks to always count as good
	if (r.ignore_manually_checked && manuallyChecked === 1 && isMissing !== 1) {
		return 0;
	}

	// Completeness check: Missing tracks from the album release
	if (r.flag_missing_tracks && isMissing === 1) return 1;

	// Quality rating checks
	if (r.flag_bad_quality && quality === 'bad') return 1;
	if (r.flag_needs_upgrade && quality === 'needs_upgrade') return 1;
	if (r.flag_acceptable_quality && quality === 'acceptable') return 1;
	if (r.flag_good_quality && quality === 'good') return 1;

	// Audio format checks
	if (r.flag_lossy) {
		const isLossy = ['MP3_320', 'MP3_V0', 'MP3_192', 'MP3_128', 'AAC_256', 'OGG', 'OTHER'].includes(format);
		if (isLossy) return 1;
	}
	if (r.flag_mp3 && format.startsWith('MP3')) return 1;
	if (r.flag_mp3_320 && format === 'MP3_320') return 1;
	if (r.flag_mp3_v0 && format === 'MP3_V0') return 1;
	if (r.flag_mp3_192 && format === 'MP3_192') return 1;
	if (r.flag_mp3_128 && format === 'MP3_128') return 1;
	if (r.flag_aac_256 && format === 'AAC_256') return 1;
	if (r.flag_ogg && format === 'OGG') return 1;
	if (r.flag_other_format && format === 'OTHER') return 1;
	if (r.flag_wav_aiff && (format === 'WAV' || format === 'AIFF')) return 1;

	// Minimum bitrate threshold check
	if (r.min_bitrate_kbps > 0 && bitrateKbps && bitrateKbps > 0 && bitrateKbps < r.min_bitrate_kbps) {
		return 1;
	}

	// Censorship checks
	if (r.flag_censored && censorship === 'censored') return 1;
	if (r.flag_clean && censorship === 'clean_original') return 1;
	if (r.flag_unknown_censorship && censorship === 'unknown') return 1;

	// Lyrics checks
	if (r.flag_missing_lyrics && lyrics === 'missing') return 1;
	if (r.flag_unsynced_lyrics && lyrics === 'unsynced_lrc') return 1;
	if (r.flag_plain_lyrics && lyrics === 'plain_txt') return 1;
	if (r.flag_censored_lyrics && lyrics === 'censored_lrc') return 1;

	return 0;
}

export function updateGlobalFixerRules(rules: Partial<FixerRules>): Required<FixerRules> {
	const normalized = normalizeFixerRules(rules);
	const rulesJson = JSON.stringify(normalized);
	cachedGlobalFixerRules = normalized;

	const allTracks = db.prepare('SELECT id, quality_rating, censorship, lyrics, format, is_missing, bitrate_kbps, manually_checked FROM tracks').all() as Track[];
	const updateTrackStmt = db.prepare("UPDATE tracks SET needs_attention = ?, updated_at = datetime('now') WHERE id = ?");
	const updateAlbumsStmt = db.prepare("UPDATE albums SET fixer_rules = ? WHERE fixer_rules IS NOT NULL");

	const tx = db.transaction(() => {
		db.prepare("INSERT OR REPLACE INTO system_metadata (key, value) VALUES ('global_fixer_rules', ?)").run(rulesJson);
		updateAlbumsStmt.run(rulesJson);
		for (const t of allTracks) {
			const na = computeNeedsAttention(
				t.quality_rating,
				t.censorship,
				t.lyrics,
				t.format,
				normalized,
				t.is_missing ?? 0,
				t.bitrate_kbps,
				t.manually_checked ?? 0
			);
			updateTrackStmt.run(na, t.id);
		}
	});
	tx();

	return { ...normalized };
}

export function getAlbumFixerRules(_albumId?: number): Required<FixerRules> {
	return getGlobalFixerRules();
}

export function updateAlbumFixerRules(
	albumId: number,
	rules: FixerRules,
	_applyToAll: boolean = true
): { album: Album; tracks: Track[] } | null {
	const existing = getAlbumById(albumId);
	if (!existing) {
		return null;
	}
	updateGlobalFixerRules(rules);
	return getAlbumById(albumId);
}

/**
 * Builds dynamic SQL condition matching tracks with audio quality / format / bitrate issues
 * according to the user's active Global Fixer Rules.
 */
function buildAudioIssueSqlCondition(rules: Required<FixerRules>, prefix: string = ''): string {
	const p = prefix ? `${prefix}.` : '';
	const parts: string[] = [];

	const badQualities: string[] = [];
	if (rules.flag_bad_quality) badQualities.push("'bad'");
	if (rules.flag_needs_upgrade) badQualities.push("'needs_upgrade'");
	if (rules.flag_acceptable_quality) badQualities.push("'acceptable'");
	if (rules.flag_good_quality) badQualities.push("'good'");
	if (badQualities.length > 0) {
		parts.push(`${p}quality_rating IN (${badQualities.join(', ')})`);
	}

	const badFormats = new Set<string>();
	if (rules.flag_lossy) {
		['MP3_320', 'MP3_V0', 'MP3_192', 'MP3_128', 'AAC_256', 'OGG', 'OTHER'].forEach((f) => badFormats.add(`'${f}'`));
	}
	if (rules.flag_mp3) {
		['MP3_320', 'MP3_V0', 'MP3_192', 'MP3_128'].forEach((f) => badFormats.add(`'${f}'`));
	}
	if (rules.flag_mp3_320) badFormats.add("'MP3_320'");
	if (rules.flag_mp3_v0) badFormats.add("'MP3_V0'");
	if (rules.flag_mp3_192) badFormats.add("'MP3_192'");
	if (rules.flag_mp3_128) badFormats.add("'MP3_128'");
	if (rules.flag_aac_256) badFormats.add("'AAC_256'");
	if (rules.flag_ogg) badFormats.add("'OGG'");
	if (rules.flag_other_format) badFormats.add("'OTHER'");
	if (rules.flag_wav_aiff) {
		badFormats.add("'WAV'");
		badFormats.add("'AIFF'");
	}
	if (badFormats.size > 0) {
		parts.push(`${p}format IN (${Array.from(badFormats).join(', ')})`);
	}

	if (rules.min_bitrate_kbps > 0) {
		parts.push(`(${p}bitrate_kbps > 0 AND ${p}bitrate_kbps < ${Math.floor(rules.min_bitrate_kbps)})`);
	}

	if (parts.length === 0) return '0 = 1';
	const combined = `(${parts.join(' OR ')})`;
	if (rules.ignore_manually_checked) {
		return `(${p}manually_checked = 0 AND ${combined})`;
	}
	return combined;
}

function buildCensorshipIssueSqlCondition(rules: Required<FixerRules>, prefix: string = ''): string {
	const p = prefix ? `${prefix}.` : '';
	const statuses: string[] = [];
	if (rules.flag_censored) statuses.push("'censored'");
	if (rules.flag_clean) statuses.push("'clean_original'");
	if (rules.flag_unknown_censorship) statuses.push("'unknown'");
	if (statuses.length === 0) return '0 = 1';
	const cond = `${p}censorship IN (${statuses.join(', ')})`;
	if (rules.ignore_manually_checked) {
		return `(${p}manually_checked = 0 AND ${cond})`;
	}
	return cond;
}

export function getStats(): CollectionStats {
	const albumCount = (db.prepare('SELECT COUNT(*) as count FROM albums').get() as { count: number }).count;
	const trackCount = (db.prepare('SELECT COUNT(*) as count FROM tracks').get() as { count: number }).count;

	if (trackCount === 0) {
		return {
			total_albums: albumCount,
			total_tracks: 0,
			flac_count: 0,
			mp3_count: 0,
			other_format_count: 0,
			bad_quality_count: 0,
			censored_count: 0,
			missing_lyrics_count: 0,
			missing_tracks_count: 0,
			synced_lyrics_count: 0,
			unsynced_lyrics_count: 0,
			censored_lyrics_count: 0,
			plain_lyrics_count: 0,
			total_needs_attention: 0,
			health_score: 100
		};
	}

	const formatCounts = db.prepare(`
		SELECT 
			SUM(CASE WHEN format IN ('FLAC', 'ALAC', 'WAV', 'AIFF') THEN 1 ELSE 0 END) as flac_count,
			SUM(CASE WHEN format LIKE 'MP3%' THEN 1 ELSE 0 END) as mp3_count,
			SUM(CASE WHEN format NOT IN ('FLAC', 'ALAC', 'WAV', 'AIFF') AND format NOT LIKE 'MP3%' THEN 1 ELSE 0 END) as other_count
		FROM tracks
	`).get() as { flac_count: number; mp3_count: number; other_count: number };

	const globalRules = getGlobalFixerRules();
	const audioIssueCond = buildAudioIssueSqlCondition(globalRules);
	const censorshipIssueCond = buildCensorshipIssueSqlCondition(globalRules);

	const issueCounts = db.prepare(`
		SELECT
			SUM(CASE WHEN ${audioIssueCond} THEN 1 ELSE 0 END) as bad_quality,
			SUM(CASE WHEN ${censorshipIssueCond} THEN 1 ELSE 0 END) as censored,
			SUM(CASE WHEN lyrics = 'missing' THEN 1 ELSE 0 END) as missing_lyrics,
			SUM(CASE WHEN is_missing = 1 THEN 1 ELSE 0 END) as missing_tracks,
			SUM(CASE WHEN lyrics = 'synced_lrc' THEN 1 ELSE 0 END) as synced_lyrics,
			SUM(CASE WHEN lyrics = 'unsynced_lrc' THEN 1 ELSE 0 END) as unsynced_lyrics,
			SUM(CASE WHEN lyrics = 'censored_lrc' THEN 1 ELSE 0 END) as censored_lyrics,
			SUM(CASE WHEN lyrics = 'plain_txt' THEN 1 ELSE 0 END) as plain_lyrics,
			SUM(CASE WHEN needs_attention = 1 THEN 1 ELSE 0 END) as needs_attention,
			SUM(CASE WHEN manually_checked = 1 THEN 1 ELSE 0 END) as checked_tracks
		FROM tracks
	`).get() as {
		bad_quality: number;
		censored: number;
		missing_lyrics: number;
		missing_tracks: number;
		synced_lyrics: number;
		unsynced_lyrics: number;
		censored_lyrics: number;
		plain_lyrics: number;
		needs_attention: number;
		checked_tracks: number;
	};

	// Health score is percentage of tracks with NO issues
	const goodTracks = Math.max(0, trackCount - (issueCounts.needs_attention || 0));
	const healthScore = Math.round((goodTracks / trackCount) * 100);

	return {
		total_albums: albumCount,
		total_tracks: trackCount,
		flac_count: formatCounts.flac_count || 0,
		mp3_count: formatCounts.mp3_count || 0,
		other_format_count: formatCounts.other_count || 0,
		bad_quality_count: issueCounts.bad_quality || 0,
		censored_count: issueCounts.censored || 0,
		missing_lyrics_count: issueCounts.missing_lyrics || 0,
		missing_tracks_count: issueCounts.missing_tracks || 0,
		synced_lyrics_count: issueCounts.synced_lyrics || 0,
		unsynced_lyrics_count: issueCounts.unsynced_lyrics || 0,
		censored_lyrics_count: issueCounts.censored_lyrics || 0,
		plain_lyrics_count: issueCounts.plain_lyrics || 0,
		checked_tracks_count: issueCounts.checked_tracks || 0,
		total_needs_attention: issueCounts.needs_attention || 0,
		health_score: healthScore
	};
}

export function getAlbums(searchQuery?: string, filter?: string, options?: SearchFilters): Album[] {
	const parsed = parseSearchQuery(searchQuery || '');
	const effectiveFormat = options?.format || parsed.format;
	const effectiveNotFormat = options?.notFormat || parsed.notFormat;
	const effectiveCensorship = options?.censorship || parsed.censorship;
	const effectiveNotCensorship = options?.notCensorship || parsed.notCensorship;
	const effectiveLyrics = options?.lyrics || parsed.lyrics;
	const effectiveNotLyrics = options?.notLyrics || parsed.notLyrics;
	const effectiveQuality = options?.quality || parsed.quality;
	const effectiveChecked = options?.manuallyChecked !== undefined ? options.manuallyChecked : parsed.manuallyChecked;
	const effectiveText = options?.search !== undefined ? options.search : parsed.search;

	const globalRules = getGlobalFixerRules();
	const albumAudioIssueCond = buildAudioIssueSqlCondition(globalRules, 't');
	const albumCensorshipIssueCond = buildCensorshipIssueSqlCondition(globalRules, 't');

	let sql = `
		SELECT 
			a.*,
			COUNT(t.id) as track_count,
			SUM(CASE WHEN ${albumAudioIssueCond} THEN 1 ELSE 0 END) as bad_quality_count,
			SUM(CASE WHEN ${albumCensorshipIssueCond} THEN 1 ELSE 0 END) as censored_count,
			SUM(CASE WHEN t.lyrics = 'missing' THEN 1 ELSE 0 END) as missing_lyrics_count,
			SUM(CASE WHEN t.is_missing = 1 THEN 1 ELSE 0 END) as missing_tracks_count,
			SUM(CASE WHEN t.needs_attention = 1 THEN 1 ELSE 0 END) as needs_attention_count,
			SUM(CASE WHEN t.manually_checked = 1 THEN 1 ELSE 0 END) as checked_count
	`;

	const trackConditions: string[] = [];
	const trackParams: (string | number)[] = [];

	if (effectiveChecked !== undefined) {
		trackConditions.push("t2.manually_checked = ?");
		trackParams.push(effectiveChecked);
	}

	if (effectiveNotFormat) {
		if (effectiveNotFormat === 'FLAC') {
			trackConditions.push("t2.format != 'FLAC'");
		} else if (effectiveNotFormat === 'MP3') {
			trackConditions.push("t2.format NOT LIKE 'MP3%'");
		} else {
			trackConditions.push("t2.format != ?");
			trackParams.push(effectiveNotFormat);
		}
	}

	if (effectiveFormat) {
		if (effectiveFormat === 'MP3') {
			trackConditions.push("t2.format LIKE 'MP3%'");
		} else {
			trackConditions.push("t2.format = ?");
			trackParams.push(effectiveFormat);
		}
	}

	if (effectiveCensorship) {
		trackConditions.push("t2.censorship = ?");
		trackParams.push(effectiveCensorship);
	}
	if (effectiveNotCensorship) {
		trackConditions.push("t2.censorship != ?");
		trackParams.push(effectiveNotCensorship);
	}

	if (effectiveLyrics) {
		trackConditions.push("t2.lyrics = ?");
		trackParams.push(effectiveLyrics);
	}
	if (effectiveNotLyrics) {
		trackConditions.push("t2.lyrics != ?");
		trackParams.push(effectiveNotLyrics);
	}

	if (effectiveQuality) {
		if (effectiveQuality === 'bad') {
			trackConditions.push("t2.quality_rating IN ('bad', 'needs_upgrade')");
		} else if (effectiveQuality === 'good') {
			trackConditions.push("t2.quality_rating IN ('good', 'perfect')");
		} else {
			trackConditions.push("t2.quality_rating = ?");
			trackParams.push(effectiveQuality);
		}
	}

	const selectParams: (string | number)[] = [];
	const whereParams: (string | number)[] = [];

	if (trackConditions.length > 0) {
		sql += `, (SELECT COUNT(*) FROM tracks t2 WHERE t2.album_id = a.id AND ${trackConditions.join(' AND ')}) as matched_tracks_count`;
		selectParams.push(...trackParams);
	}

	sql += `
		FROM albums a
		LEFT JOIN tracks t ON t.album_id = a.id
	`;

	const conditions: string[] = [];

	if (trackConditions.length > 0) {
		const subConds = trackConditions.map((c) => c.replace(/t2\./g, ''));
		conditions.push(`a.id IN (SELECT album_id FROM tracks WHERE ${subConds.join(' AND ')})`);
		whereParams.push(...trackParams);
	}

	if (effectiveText && effectiveText.trim()) {
		conditions.push('(a.title LIKE ? OR a.artist LIKE ? OR a.genre LIKE ? OR a.id IN (SELECT album_id FROM tracks WHERE title LIKE ? OR artist LIKE ?))');
		const q = `%${effectiveText.trim()}%`;
		whereParams.push(q, q, q, q, q);
	}

	if (filter === 'needs_attention') {
		conditions.push(`a.id IN (SELECT album_id FROM tracks WHERE needs_attention = 1)`);
	} else if (filter === 'bad_quality') {
		conditions.push(`a.id IN (SELECT album_id FROM tracks WHERE quality_rating IN ('bad', 'needs_upgrade'))`);
	} else if (filter === 'censored') {
		conditions.push(`a.id IN (SELECT album_id FROM tracks WHERE censorship = 'censored')`);
	} else if (filter === 'missing_lyrics') {
		conditions.push(`a.id IN (SELECT album_id FROM tracks WHERE lyrics = 'missing')`);
	} else if (filter === 'unsynced_lyrics') {
		conditions.push(`a.id IN (SELECT album_id FROM tracks WHERE lyrics = 'unsynced_lrc')`);
	} else if (filter === 'all_good') {
		conditions.push(`a.id NOT IN (SELECT album_id FROM tracks WHERE needs_attention = 1) AND a.id IN (SELECT album_id FROM tracks)`);
	} else if (filter === 'unverified') {
		conditions.push(`a.id IN (SELECT album_id FROM tracks WHERE manually_checked = 0)`);
	} else if (filter === 'verified') {
		conditions.push(`a.id NOT IN (SELECT album_id FROM tracks WHERE manually_checked = 0) AND a.id IN (SELECT album_id FROM tracks)`);
	}

	if (conditions.length > 0) {
		sql += ` WHERE ` + conditions.join(' AND ');
	}

	sql += ` GROUP BY a.id ORDER BY a.artist COLLATE NOCASE ASC, a.release_year ASC, a.title COLLATE NOCASE ASC`;

	const finalParams = [...selectParams, ...whereParams];
	const albums = db.prepare(sql).all(...finalParams) as Album[];
	for (const alb of albums) {
		if (alb.fixer_rules) {
			try {
				alb.parsed_fixer_rules = JSON.parse(alb.fixer_rules);
			} catch {}
		}
	}
	return albums;
}

export function searchVaultTracks(
	searchQuery?: string,
	filters?: SearchFilters,
	limit: number = 150,
	offset: number = 0
): { tracks: Track[]; total: number } {
	const parsed = parseSearchQuery(searchQuery || '');
	const effectiveFormat = filters?.format || parsed.format;
	const effectiveNotFormat = filters?.notFormat || parsed.notFormat;
	const effectiveCensorship = filters?.censorship || parsed.censorship;
	const effectiveNotCensorship = filters?.notCensorship || parsed.notCensorship;
	const effectiveLyrics = filters?.lyrics || parsed.lyrics;
	const effectiveNotLyrics = filters?.notLyrics || parsed.notLyrics;
	const effectiveQuality = filters?.quality || parsed.quality;
	const effectiveChecked = filters?.manuallyChecked !== undefined ? filters.manuallyChecked : parsed.manuallyChecked;
	const effectiveText = filters?.search !== undefined ? filters.search : parsed.search;

	let sql = `
		SELECT 
			t.*,
			a.title as album_title,
			a.artist as album_artist,
			a.cover_url as album_cover_url,
			a.release_year as album_year
		FROM tracks t
		JOIN albums a ON a.id = t.album_id
	`;
	let countSql = `
		SELECT COUNT(*) as count
		FROM tracks t
		JOIN albums a ON a.id = t.album_id
	`;

	const conditions: string[] = [];
	const params: (string | number)[] = [];

	if (effectiveChecked !== undefined) {
		conditions.push("t.manually_checked = ?");
		params.push(effectiveChecked);
	}

	if (effectiveNotFormat) {
		if (effectiveNotFormat === 'FLAC') {
			conditions.push("t.format != 'FLAC'");
		} else if (effectiveNotFormat === 'MP3') {
			conditions.push("t.format NOT LIKE 'MP3%'");
		} else {
			conditions.push("t.format != ?");
			params.push(effectiveNotFormat);
		}
	}

	if (effectiveFormat) {
		if (effectiveFormat === 'MP3') {
			conditions.push("t.format LIKE 'MP3%'");
		} else {
			conditions.push("t.format = ?");
			params.push(effectiveFormat);
		}
	}

	if (effectiveCensorship) {
		conditions.push("t.censorship = ?");
		params.push(effectiveCensorship);
	}
	if (effectiveNotCensorship) {
		conditions.push("t.censorship != ?");
		params.push(effectiveNotCensorship);
	}

	if (effectiveLyrics) {
		conditions.push("t.lyrics = ?");
		params.push(effectiveLyrics);
	}
	if (effectiveNotLyrics) {
		conditions.push("t.lyrics != ?");
		params.push(effectiveNotLyrics);
	}

	if (effectiveQuality) {
		if (effectiveQuality === 'bad') {
			conditions.push("t.quality_rating IN ('bad', 'needs_upgrade')");
		} else if (effectiveQuality === 'good') {
			conditions.push("t.quality_rating IN ('good', 'perfect')");
		} else {
			conditions.push("t.quality_rating = ?");
			params.push(effectiveQuality);
		}
	}

	if (filters?.filter === 'needs_attention') {
		conditions.push('t.needs_attention = 1');
	}

	if (effectiveText && effectiveText.trim()) {
		conditions.push('(t.title LIKE ? OR t.artist LIKE ? OR a.title LIKE ? OR a.artist LIKE ?)');
		const q = `%${effectiveText.trim()}%`;
		params.push(q, q, q, q);
	}

	if (conditions.length > 0) {
		const whereClause = ' WHERE ' + conditions.join(' AND ');
		sql += whereClause;
		countSql += whereClause;
	}

	sql += ` ORDER BY t.needs_attention DESC, a.artist COLLATE NOCASE ASC, a.title COLLATE NOCASE ASC, t.disc_number ASC, t.track_number ASC`;

	const total = (db.prepare(countSql).get(...params) as { count: number }).count;

	if (limit) {
		sql += ` LIMIT ? OFFSET ?`;
		const tracks = db.prepare(sql).all(...params, limit, offset) as Track[];
		return { tracks, total };
	}

	const tracks = db.prepare(sql).all(...params) as Track[];
	return { tracks, total };
}

export function getAlbumById(id: number): { album: Album; tracks: Track[] } | null {
	const album = db.prepare(`
		SELECT 
			a.*,
			COUNT(t.id) as track_count,
			SUM(CASE WHEN t.quality_rating IN ('bad', 'needs_upgrade') THEN 1 ELSE 0 END) as bad_quality_count,
			SUM(CASE WHEN t.censorship = 'censored' THEN 1 ELSE 0 END) as censored_count,
			SUM(CASE WHEN t.lyrics = 'missing' THEN 1 ELSE 0 END) as missing_lyrics_count,
			SUM(CASE WHEN t.is_missing = 1 THEN 1 ELSE 0 END) as missing_tracks_count,
			SUM(CASE WHEN t.needs_attention = 1 THEN 1 ELSE 0 END) as needs_attention_count,
			SUM(CASE WHEN t.manually_checked = 1 THEN 1 ELSE 0 END) as checked_count
		FROM albums a
		LEFT JOIN tracks t ON t.album_id = a.id
		WHERE a.id = ?
		GROUP BY a.id
	`).get(id) as Album | undefined;

	if (!album) return null;

	if (album.fixer_rules) {
		try {
			album.parsed_fixer_rules = JSON.parse(album.fixer_rules);
		} catch {}
	}

	const tracks = db.prepare(`
		SELECT * FROM tracks
		WHERE album_id = ?
		ORDER BY disc_number ASC, track_number ASC
	`).all(id) as Track[];

	return { album, tracks };
}

export const getAlbumWithTracks = getAlbumById;

export function createAlbum(
	albumData: {
		title: string;
		artist: string;
		release_year?: number | null;
		genre?: string | null;
		cover_url?: string | null;
		media_type?: string | null;
		musicbrainz_id?: string | null;
		notes?: string | null;
	},
	tracksData: Array<{
		disc_number?: number;
		track_number: number;
		title: string;
		artist?: string | null;
		duration_ms?: number | null;
		format?: AudioFormat;
		bitrate_kbps?: number | null;
		sample_rate?: number | null;
		bits_per_sample?: number | null;
		quality_rating?: QualityRating;
		censorship?: CensorshipStatus;
		lyrics?: LyricsStatus;
		manually_checked?: number;
		notes?: string | null;
		file_path?: string | null;
		lyrics_text?: string | null;
		cover_url?: string | null;
	}> = []
): number {
	const insertAlbum = db.prepare(`
		INSERT INTO albums (musicbrainz_id, title, artist, release_year, genre, cover_url, media_type, notes, is_singles_container)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
	`);

	const insertTrack = db.prepare(`
		INSERT INTO tracks (album_id, disc_number, track_number, title, artist, duration_ms, format, bitrate_kbps, sample_rate, bits_per_sample, quality_rating, censorship, lyrics, needs_attention, manually_checked, notes, file_path, lyrics_text, cover_url)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
	`);

	const transaction = db.transaction(() => {
		const result = insertAlbum.run(
			albumData.musicbrainz_id ?? null,
			albumData.title.trim(),
			albumData.artist.trim(),
			albumData.release_year ?? null,
			albumData.genre?.trim() ?? null,
			albumData.cover_url?.trim() ?? null,
			albumData.media_type?.trim() ?? 'Digital',
			albumData.notes?.trim() ?? null,
			albumData.title.trim().toLowerCase() === 'singles' ? 1 : 0
		);

		const albumId = Number(result.lastInsertRowid);

		const globalRules = getGlobalFixerRules();
		for (const t of tracksData) {
			const format = t.format || 'FLAC';
			const quality = t.quality_rating || 'good';
			const censorship = t.censorship || 'unknown';
			const lyrics = t.lyrics || 'missing';
			const needsAtt = computeNeedsAttention(
				quality,
				censorship,
				lyrics,
				format,
				globalRules,
				0,
				t.bitrate_kbps ?? null,
				t.manually_checked || 0
			);

			insertTrack.run(
				albumId,
				t.disc_number || 1,
				t.track_number,
				t.title.trim(),
				t.artist?.trim() ?? null,
				t.duration_ms ?? null,
				format,
				t.bitrate_kbps ?? null,
				t.sample_rate ?? null,
				t.bits_per_sample ?? null,
				quality,
				censorship,
				lyrics,
				needsAtt,
				t.manually_checked || 0,
				t.notes?.trim() ?? null,
				t.file_path?.trim() ?? null,
				t.lyrics_text ?? null,
				t.cover_url?.trim() ?? null
			);
		}

		return albumId;
	});

	return transaction();
}

export function updateAlbum(
	id: number,
	data: Partial<{
		title: string;
		artist: string;
		release_year: number | null;
		genre: string | null;
		cover_url: string | null;
		media_type: string | null;
		notes: string | null;
	}>
): void {
	const updates: string[] = ['updated_at = datetime(\'now\')'];
	const params: (string | number | null)[] = [];

	if (data.title !== undefined) {
		updates.push('title = ?');
		params.push(data.title.trim());
	}
	if (data.artist !== undefined) {
		updates.push('artist = ?');
		params.push(data.artist.trim());
	}
	if (data.release_year !== undefined) {
		updates.push('release_year = ?');
		params.push(data.release_year);
	}
	if (data.genre !== undefined) {
		updates.push('genre = ?');
		params.push(data.genre?.trim() ?? null);
	}
	if (data.cover_url !== undefined) {
		updates.push('cover_url = ?');
		params.push(data.cover_url?.trim() ?? null);
	}
	if (data.media_type !== undefined) {
		updates.push('media_type = ?');
		params.push(data.media_type?.trim() ?? null);
	}
	if (data.notes !== undefined) {
		updates.push('notes = ?');
		params.push(data.notes?.trim() ?? null);
	}

	params.push(id);
	db.prepare(`UPDATE albums SET ${updates.join(', ')} WHERE id = ?`).run(...params);
}

export function deleteAlbum(id: number): void {
	db.prepare("DELETE FROM starred_items WHERE item_type = 'album' AND item_id = ?").run(id);
	db.prepare('DELETE FROM albums WHERE id = ?').run(id);
}

export function deleteAlbums(ids: number[]): void {
	if (!ids || ids.length === 0) return;
	const stmt = db.prepare('DELETE FROM albums WHERE id = ?');
	const starStmt = db.prepare("DELETE FROM starred_items WHERE item_type = 'album' AND item_id = ?");
	const tx = db.transaction(() => {
		for (const id of ids) {
			starStmt.run(id);
			stmt.run(id);
		}
	});
	tx();
}

export function updateTrack(
	id: number,
	data: Partial<{
		disc_number: number;
		track_number: number;
		title: string;
		artist: string | null;
		duration_ms: number | null;
		format: AudioFormat;
		bitrate_kbps: number | null;
		sample_rate: number | null;
		bits_per_sample: number | null;
		quality_rating: QualityRating;
		censorship: CensorshipStatus;
		lyrics: LyricsStatus;
		notes: string | null;
		file_path: string | null;
		lyrics_text: string | null;
		cover_url: string | null;
		needs_attention: number;
		manually_checked: number;
		is_missing: number;
	}>
): Track {
	const current = db.prepare('SELECT * FROM tracks WHERE id = ?').get(id) as Track | undefined;
	if (!current) throw new Error(`Track with id ${id} not found`);

	const newFormat = data.format ?? current.format;
	const newQuality = data.quality_rating ?? current.quality_rating;
	const newCensorship = data.censorship ?? current.censorship;
	const newLyrics = data.lyrics ?? current.lyrics;
	const newIsMissing = data.is_missing ?? (current.is_missing ?? 0);
	const newBitrate = data.bitrate_kbps !== undefined ? data.bitrate_kbps : current.bitrate_kbps;
	const newChecked = data.manually_checked ?? (current.manually_checked ?? 0);
	const rules = getGlobalFixerRules();
	const autoNeedsAtt = computeNeedsAttention(
		newQuality,
		newCensorship,
		newLyrics,
		newFormat,
		rules,
		newIsMissing,
		newBitrate,
		newChecked
	);
	const needsAttention = data.needs_attention !== undefined ? data.needs_attention : autoNeedsAtt;

	db.prepare(`
		UPDATE tracks SET
			disc_number = COALESCE(?, disc_number),
			track_number = COALESCE(?, track_number),
			title = COALESCE(?, title),
			artist = CASE WHEN ? = 1 THEN ? ELSE artist END,
			duration_ms = CASE WHEN ? = 1 THEN ? ELSE duration_ms END,
			format = ?,
			bitrate_kbps = CASE WHEN ? = 1 THEN ? ELSE bitrate_kbps END,
			sample_rate = CASE WHEN ? = 1 THEN ? ELSE sample_rate END,
			bits_per_sample = CASE WHEN ? = 1 THEN ? ELSE bits_per_sample END,
			quality_rating = ?,
			censorship = ?,
			lyrics = ?,
			needs_attention = ?,
			manually_checked = CASE WHEN ? = 1 THEN ? ELSE manually_checked END,
			is_missing = CASE WHEN ? = 1 THEN ? ELSE is_missing END,
			notes = CASE WHEN ? = 1 THEN ? ELSE notes END,
			file_path = CASE WHEN ? = 1 THEN ? ELSE file_path END,
			lyrics_text = CASE WHEN ? = 1 THEN ? ELSE lyrics_text END,
			cover_url = CASE WHEN ? = 1 THEN ? ELSE cover_url END,
			updated_at = datetime('now')
		WHERE id = ?
	`).run(
		data.disc_number,
		data.track_number,
		data.title?.trim(),
		data.artist !== undefined ? 1 : 0,
		data.artist?.trim() ?? null,
		data.duration_ms !== undefined ? 1 : 0,
		data.duration_ms ?? null,
		newFormat,
		data.bitrate_kbps !== undefined ? 1 : 0,
		data.bitrate_kbps ?? null,
		data.sample_rate !== undefined ? 1 : 0,
		data.sample_rate ?? null,
		data.bits_per_sample !== undefined ? 1 : 0,
		data.bits_per_sample ?? null,
		newQuality,
		newCensorship,
		newLyrics,
		needsAttention,
		data.manually_checked !== undefined ? 1 : 0,
		data.manually_checked ?? 0,
		data.is_missing !== undefined ? 1 : 0,
		data.is_missing ?? 0,
		data.notes !== undefined ? 1 : 0,
		data.notes?.trim() ?? null,
		data.file_path !== undefined ? 1 : 0,
		data.file_path?.trim() ?? null,
		data.lyrics_text !== undefined ? 1 : 0,
		data.lyrics_text ?? null,
		data.cover_url !== undefined ? 1 : 0,
		data.cover_url ?? null,
		id
	);

	return db.prepare('SELECT * FROM tracks WHERE id = ?').get(id) as Track;
}

export function batchUpdateAlbumTracks(
	albumId: number,
	updates: Partial<{
		format: AudioFormat;
		quality_rating: QualityRating;
		censorship: CensorshipStatus;
		lyrics: LyricsStatus;
		manually_checked: number;
	}>
): void {
	const tracks = db.prepare('SELECT * FROM tracks WHERE album_id = ?').all(albumId) as Track[];
	const rules = getAlbumFixerRules(albumId);
	const updateStmt = db.prepare(`
		UPDATE tracks SET
			format = ?,
			quality_rating = ?,
			censorship = ?,
			lyrics = ?,
			needs_attention = ?,
			manually_checked = CASE WHEN ? = 1 THEN ? ELSE manually_checked END,
			updated_at = datetime('now')
		WHERE id = ?
	`);

	const hasChecked = updates.manually_checked !== undefined ? 1 : 0;
	const checkedVal = updates.manually_checked ?? 0;

	const transaction = db.transaction(() => {
		for (const track of tracks) {
			const format = updates.format ?? track.format;
			const quality = updates.quality_rating ?? track.quality_rating;
			const censorship = updates.censorship ?? track.censorship;
			const lyrics = updates.lyrics ?? track.lyrics;
			const nextChecked = hasChecked ? checkedVal : (track.manually_checked ?? 0);
			const needsAtt = computeNeedsAttention(
				quality,
				censorship,
				lyrics,
				format,
				rules,
				track.is_missing ?? 0,
				track.bitrate_kbps,
				nextChecked
			);

			updateStmt.run(format, quality, censorship, lyrics, needsAtt, hasChecked, checkedVal, track.id);
		}
	});

	transaction();
}

export function updateAlbumAndTracksFromMusicBrainz(
	albumId: number,
	albumData: {
		title?: string;
		artist?: string;
		release_year?: number | null;
		genre?: string | null;
		cover_url?: string | null;
		musicbrainz_id?: string | null;
	},
	trackUpdates: Array<{
		id: number;
		title: string;
		artist?: string | null;
		track_number: number;
		disc_number?: number;
		file_path?: string | null;
	}>,
	missingTracksToAdd?: Array<{
		disc_number?: number;
		track_number: number;
		title: string;
		artist?: string | null;
		duration_ms?: number | null;
	}>
): { album: Album; tracks: Track[] } | null {
	const albumRes = getAlbumWithTracks(albumId);
	if (!albumRes) return null;

	const rules = getAlbumFixerRules(albumId);

	const transaction = db.transaction(() => {
		// 1. Update album
		const albumSets: string[] = ["updated_at = datetime('now')"];
		const albumParams: any[] = [];
		if (albumData.title !== undefined) {
			albumSets.push('title = ?');
			albumParams.push(albumData.title.trim());
		}
		if (albumData.artist !== undefined) {
			albumSets.push('artist = ?');
			albumParams.push(albumData.artist.trim());
		}
		if (albumData.release_year !== undefined) {
			albumSets.push('release_year = ?');
			albumParams.push(albumData.release_year);
		}
		if (albumData.genre !== undefined) {
			albumSets.push('genre = ?');
			albumParams.push(albumData.genre?.trim() ?? null);
		}
		if (albumData.cover_url !== undefined) {
			albumSets.push('cover_url = ?');
			albumParams.push(albumData.cover_url?.trim() ?? null);
		}
		if (albumData.musicbrainz_id !== undefined) {
			albumSets.push('musicbrainz_id = ?');
			albumParams.push(albumData.musicbrainz_id?.trim() ?? null);
		}

		albumParams.push(albumId);
		db.prepare(`UPDATE albums SET ${albumSets.join(', ')} WHERE id = ?`).run(...albumParams);

		// 2. Update each track
		const updateTrackStmt = db.prepare(`
			UPDATE tracks SET
				title = ?,
				artist = ?,
				track_number = ?,
				disc_number = ?,
				file_path = COALESCE(?, file_path),
				is_missing = CASE WHEN COALESCE(?, file_path) IS NOT NULL THEN 0 ELSE is_missing END,
				needs_attention = ?,
				updated_at = datetime('now')
			WHERE id = ? AND album_id = ?
		`);

		for (const t of trackUpdates) {
			const existing = db.prepare('SELECT * FROM tracks WHERE id = ? AND album_id = ?').get(t.id, albumId) as Track | undefined;
			if (!existing) continue;

			const discNumber = t.disc_number ?? existing.disc_number;
			const trackNumber = t.track_number ?? existing.track_number;
			const title = t.title.trim();
			const artist = t.artist?.trim() ?? existing.artist;
			const newFilePath = t.file_path !== undefined ? t.file_path : existing.file_path;
			const isMissing = newFilePath ? 0 : (existing.is_missing ?? 0);
			const manuallyChecked = existing.manually_checked ?? 0;
			const needsAtt = computeNeedsAttention(
				existing.quality_rating,
				existing.censorship,
				existing.lyrics,
				existing.format,
				rules,
				isMissing,
				existing.bitrate_kbps,
				manuallyChecked
			);

			updateTrackStmt.run(title, artist, trackNumber, discNumber, newFilePath, newFilePath, needsAtt, t.id, albumId);
		}

		// 3. Add or update missing tracks from release that have no local audio files
		if (missingTracksToAdd && missingTracksToAdd.length > 0) {
			const checkTrackStmt = db.prepare('SELECT id, is_missing FROM tracks WHERE album_id = ? AND disc_number = ? AND track_number = ?');
			const insertMissingStmt = db.prepare(`
				INSERT INTO tracks (
					album_id, disc_number, track_number, title, artist, duration_ms,
					format, quality_rating, censorship, lyrics, needs_attention,
					manually_checked, is_missing, notes, file_path, lyrics_text
				) VALUES (
					?, ?, ?, ?, ?, ?,
					'OTHER', 'needs_upgrade', 'unknown', 'missing', 1,
					0, 1, '[Missing Song] Missing from local album on disk', NULL, NULL
				)
			`);
			const updateMissingStmt = db.prepare(`
				UPDATE tracks SET
					title = ?,
					artist = ?,
					duration_ms = ?,
					is_missing = 1,
					needs_attention = 1,
					notes = '[Missing Song] Missing from local album on disk',
					updated_at = datetime('now')
				WHERE id = ?
			`);

			for (const mt of missingTracksToAdd) {
				const existing = checkTrackStmt.get(albumId, mt.disc_number, mt.track_number) as { id: number; is_missing: number } | undefined;
				if (!existing) {
					insertMissingStmt.run(
						albumId,
						mt.disc_number,
						mt.track_number,
						mt.title.trim(),
						mt.artist?.trim() ?? albumData.artist ?? null,
						mt.duration_ms ?? null
					);
				} else if (existing.is_missing === 1) {
					updateMissingStmt.run(
						mt.title.trim(),
						mt.artist?.trim() ?? albumData.artist ?? null,
						mt.duration_ms ?? null,
						existing.id
					);
				}
			}
		}
	});

	transaction();
	return getAlbumWithTracks(albumId);
}

export function addTrackToAlbum(
	albumId: number,
	trackData: {
		disc_number?: number;
		track_number?: number;
		title: string;
		artist?: string | null;
		duration_ms?: number | null;
		format?: AudioFormat;
		bitrate_kbps?: number | null;
		sample_rate?: number | null;
		bits_per_sample?: number | null;
		quality_rating?: QualityRating;
		censorship?: CensorshipStatus;
		lyrics?: LyricsStatus;
		manually_checked?: number;
		is_missing?: number;
		notes?: string | null;
		file_path?: string | null;
		lyrics_text?: string | null;
		cover_url?: string | null;
	}
): number {
	let trackNumber = trackData.track_number;
	if (!trackNumber) {
		const maxRow = db.prepare(`
			SELECT MAX(track_number) as max_num FROM tracks WHERE album_id = ? AND disc_number = ?
		`).get(albumId, trackData.disc_number || 1) as { max_num: number | null };
		trackNumber = (maxRow?.max_num || 0) + 1;
	}

	const format = trackData.format || 'FLAC';
	const quality = trackData.quality_rating || 'good';
	const censorship = trackData.censorship || 'unknown';
	const lyrics = trackData.lyrics || 'missing';
	const isMissing = trackData.is_missing ?? 0;
	const rules = getGlobalFixerRules();
	const needsAtt = computeNeedsAttention(
		quality,
		censorship,
		lyrics,
		format,
		rules,
		isMissing,
		trackData.bitrate_kbps ?? null,
		trackData.manually_checked ?? 0
	);

	const result = db.prepare(`
		INSERT INTO tracks (album_id, disc_number, track_number, title, artist, duration_ms, format, bitrate_kbps, sample_rate, bits_per_sample, quality_rating, censorship, lyrics, needs_attention, manually_checked, is_missing, notes, file_path, lyrics_text, cover_url)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
	`).run(
		albumId,
		trackData.disc_number || 1,
		trackNumber,
		trackData.title.trim(),
		trackData.artist?.trim() ?? null,
		trackData.duration_ms ?? null,
		format,
		trackData.bitrate_kbps ?? null,
		trackData.sample_rate ?? null,
		trackData.bits_per_sample ?? null,
		quality,
		censorship,
		lyrics,
		needsAtt,
		trackData.manually_checked ?? 0,
		isMissing,
		trackData.notes?.trim() ?? null,
		trackData.file_path?.trim() ?? null,
		trackData.lyrics_text ?? null,
		trackData.cover_url?.trim() ?? null
	);

	return Number(result.lastInsertRowid);
}

export function deleteTrack(trackId: number): void {
	db.prepare('DELETE FROM tracks WHERE id = ?').run(trackId);
}

/**
 * Retrieve a single track by ID with its parent album title, artist, and cover
 */
export function getTrackById(
	trackId: number
): (Track & { album_title: string; album_artist: string; album_cover_url?: string | null; album_year?: number | null }) | null {
	const track = db.prepare(`
		SELECT 
			t.*,
			a.title as album_title,
			a.artist as album_artist,
			a.cover_url as album_cover_url,
			a.release_year as album_year
		FROM tracks t
		JOIN albums a ON t.album_id = a.id
		WHERE t.id = ?
	`).get(trackId) as (Track & { album_title: string; album_artist: string; album_cover_url?: string | null; album_year?: number | null }) | undefined;

	return track || null;
}

/**
 * Save lyrics text directly to a track and update lyrics status
 */
export function saveTrackLyrics(
	trackId: number,
	lyricsText: string,
	status: LyricsStatus = 'synced_lrc'
): Track {
	const current = db.prepare('SELECT * FROM tracks WHERE id = ?').get(trackId) as Track | undefined;
	if (!current) throw new Error(`Track with id ${trackId} not found`);

	const rules = getGlobalFixerRules();
	const needsAttention = computeNeedsAttention(
		current.quality_rating,
		current.censorship,
		status,
		current.format,
		rules,
		current.is_missing ?? 0,
		current.bitrate_kbps,
		current.manually_checked ?? 0
	);

	db.prepare(`
		UPDATE tracks SET
			lyrics = ?,
			lyrics_text = ?,
			needs_attention = ?,
			updated_at = datetime('now')
		WHERE id = ?
	`).run(status, lyricsText, needsAttention, trackId);

	return db.prepare('SELECT * FROM tracks WHERE id = ?').get(trackId) as Track;
}

export function getIssuesTracks(params?: {
	issueType?: string;
	format?: string;
	censorship?: string;
	lyrics?: string;
	search?: string;
	manuallyChecked?: number;
	limit?: number;
	offset?: number;
}): { tracks: Track[]; total: number } {
	let sql = `
		SELECT 
			t.*,
			a.title as album_title,
			a.artist as album_artist,
			a.cover_url as album_cover_url,
			a.release_year as album_year
		FROM tracks t
		JOIN albums a ON a.id = t.album_id
	`;

	let countSql = `
		SELECT COUNT(*) as count
		FROM tracks t
		JOIN albums a ON a.id = t.album_id
	`;

	const conditions: string[] = [];
	const queryParams: (string | number)[] = [];
	const globalRules = getGlobalFixerRules();

	if (params?.issueType === 'bad_quality') {
		conditions.push(buildAudioIssueSqlCondition(globalRules, 't'));
	} else if (params?.issueType === 'censored') {
		conditions.push(buildCensorshipIssueSqlCondition(globalRules, 't'));
	} else if (params?.issueType === 'missing_lyrics') {
		conditions.push("t.lyrics = 'missing'");
	} else if (params?.issueType === 'missing_tracks') {
		conditions.push('t.is_missing = 1');
	} else if (params?.issueType === 'unsynced_lyrics') {
		conditions.push("t.lyrics = 'unsynced_lrc'");
	} else if (params?.issueType === 'censored_lyrics') {
		conditions.push("t.lyrics = 'censored_lrc'");
	} else if (params?.issueType === 'plain_lyrics') {
		conditions.push("t.lyrics = 'plain_txt'");
	} else if (params?.issueType === 'all_issues') {
		conditions.push('t.needs_attention = 1');
	} else if (params?.issueType === 'good') {
		conditions.push('t.needs_attention = 0');
	} else if (params?.issueType === 'unverified') {
		conditions.push('t.manually_checked = 0');
	} else if (params?.issueType === 'verified') {
		conditions.push('t.manually_checked = 1');
	}

	if (params?.manuallyChecked !== undefined) {
		conditions.push('t.manually_checked = ?');
		queryParams.push(params.manuallyChecked);
	}

	if (params?.format) {
		conditions.push('t.format = ?');
		queryParams.push(params.format);
	}

	if (params?.censorship) {
		conditions.push('t.censorship = ?');
		queryParams.push(params.censorship);
	}

	if (params?.lyrics) {
		conditions.push('t.lyrics = ?');
		queryParams.push(params.lyrics);
	}

	if (params?.search && params.search.trim()) {
		conditions.push('(t.title LIKE ? OR t.artist LIKE ? OR a.title LIKE ? OR a.artist LIKE ?)');
		const q = `%${params.search.trim()}%`;
		queryParams.push(q, q, q, q);
	}

	if (conditions.length > 0) {
		const whereClause = ' WHERE ' + conditions.join(' AND ');
		sql += whereClause;
		countSql += whereClause;
	}

	sql += ` ORDER BY t.needs_attention DESC, a.artist COLLATE NOCASE ASC, a.title COLLATE NOCASE ASC, t.disc_number ASC, t.track_number ASC`;

	const total = (db.prepare(countSql).get(...queryParams) as { count: number }).count;

	if (params?.limit) {
		sql += ` LIMIT ? OFFSET ?`;
		const offset = params.offset || 0;
		const tracks = db.prepare(sql).all(...queryParams, params.limit, offset) as Track[];
		return { tracks, total };
	}

	const tracks = db.prepare(sql).all(...queryParams) as Track[];
	return { tracks, total };
}

/**
 * Subsonic & Music Server Helpers
 */

export function recordTrackPlay(trackId: number): void {
	db.prepare(`UPDATE tracks SET play_count = play_count + 1, last_played_at = datetime('now') WHERE id = ?`).run(trackId);
}

export function starItem(userId: number, itemType: 'album' | 'track' | 'artist', itemId: number): void {
	db.prepare(`
		INSERT INTO starred_items (user_id, item_type, item_id)
		VALUES (?, ?, ?)
		ON CONFLICT(user_id, item_type, item_id) DO NOTHING
	`).run(userId, itemType, itemId);
}

export function unstarItem(userId: number, itemType: 'album' | 'track' | 'artist', itemId: number): void {
	db.prepare(`DELETE FROM starred_items WHERE user_id = ? AND item_type = ? AND item_id = ?`).run(userId, itemType, itemId);
}

export function isItemStarred(userId: number, itemType: 'album' | 'track' | 'artist', itemId: number): boolean {
	const row = db.prepare(`SELECT 1 FROM starred_items WHERE user_id = ? AND item_type = ? AND item_id = ?`).get(userId, itemType, itemId);
	return !!row;
}

export function getStarredItems(userId: number): {
	albums: Album[];
	tracks: Track[];
	artistNames: string[];
} {
	const albumRows = db.prepare(`
		SELECT a.*, (SELECT COUNT(*) FROM tracks WHERE album_id = a.id) as track_count
		FROM starred_items s
		JOIN albums a ON s.item_id = a.id
		WHERE s.user_id = ? AND s.item_type = 'album'
		ORDER BY s.created_at DESC
	`).all(userId) as Album[];

	const trackRows = db.prepare(`
		SELECT t.*, a.title as album_title, a.artist as album_artist, a.cover_url as album_cover_url, a.release_year as album_year
		FROM starred_items s
		JOIN tracks t ON s.item_id = t.id
		JOIN albums a ON t.album_id = a.id
		WHERE s.user_id = ? AND s.item_type = 'track'
		ORDER BY s.created_at DESC
	`).all(userId) as Track[];

	const artistRows = db.prepare(`
		SELECT DISTINCT a.artist
		FROM starred_items s
		JOIN albums a ON s.item_id = a.id
		WHERE s.user_id = ? AND s.item_type = 'artist'
	`).all(userId) as Array<{ artist: string }>;

	return {
		albums: albumRows,
		tracks: trackRows,
		artistNames: artistRows.map(r => r.artist)
	};
}

export function getUserPlaylists(userId: number): Array<Playlist & { song_count: number; duration_ms: number; cover_url: string | null }> {
	return db.prepare(`
		SELECT p.*,
			COUNT(pt.id) as song_count,
			COALESCE(SUM(t.duration_ms), 0) as duration_ms,
			(
				SELECT a.cover_url
				FROM playlist_tracks pt2
				JOIN tracks t2 ON pt2.track_id = t2.id
				JOIN albums a ON t2.album_id = a.id
				WHERE pt2.playlist_id = p.id AND a.cover_url IS NOT NULL AND a.cover_url != ''
				ORDER BY pt2.track_order ASC
				LIMIT 1
			) as cover_url
		FROM playlists p
		LEFT JOIN playlist_tracks pt ON p.id = pt.playlist_id
		LEFT JOIN tracks t ON pt.track_id = t.id
		WHERE p.user_id = ? OR p.is_public = 1
		GROUP BY p.id
		ORDER BY p.name COLLATE NOCASE ASC
	`).all(userId) as any;
}

export function getPlaylistById(playlistId: number): (Playlist & { song_count: number; duration_ms: number; cover_url: string | null }) | null {
	const row = db.prepare(`
		SELECT p.*,
			COUNT(pt.id) as song_count,
			COALESCE(SUM(t.duration_ms), 0) as duration_ms,
			(
				SELECT a.cover_url
				FROM playlist_tracks pt2
				JOIN tracks t2 ON pt2.track_id = t2.id
				JOIN albums a ON t2.album_id = a.id
				WHERE pt2.playlist_id = p.id AND a.cover_url IS NOT NULL AND a.cover_url != ''
				ORDER BY pt2.track_order ASC
				LIMIT 1
			) as cover_url
		FROM playlists p
		LEFT JOIN playlist_tracks pt ON p.id = pt.playlist_id
		LEFT JOIN tracks t ON pt.track_id = t.id
		WHERE p.id = ?
		GROUP BY p.id
	`).get(playlistId) as any;
	return row || null;
}

export function getPlaylistTracks(playlistId: number): Track[] {
	return db.prepare(`
		SELECT t.*, a.title as album_title, a.artist as album_artist, a.cover_url as album_cover_url, a.release_year as album_year, pt.track_order
		FROM playlist_tracks pt
		JOIN tracks t ON pt.track_id = t.id
		JOIN albums a ON t.album_id = a.id
		WHERE pt.playlist_id = ?
		ORDER BY pt.track_order ASC
	`).all(playlistId) as Track[];
}

export function createPlaylist(
	userId: number,
	name: string,
	comment?: string,
	trackIds?: number[],
	isPublic: number = 0
): number {
	const res = db.prepare(`
		INSERT INTO playlists (user_id, name, comment, is_public)
		VALUES (?, ?, ?, ?)
	`).run(userId, name, comment || null, isPublic);

	const playlistId = Number(res.lastInsertRowid);

	if (trackIds && trackIds.length > 0) {
		const insertStmt = db.prepare(`
			INSERT INTO playlist_tracks (playlist_id, track_id, track_order)
			VALUES (?, ?, ?)
		`);
		const tx = db.transaction(() => {
			trackIds.forEach((tId, idx) => {
				insertStmt.run(playlistId, tId, idx + 1);
			});
		});
		tx();
	}

	return playlistId;
}

export function updatePlaylist(
	playlistId: number,
	name?: string,
	comment?: string,
	trackIdsToAdd?: number[],
	trackIndicesToRemove?: number[],
	isPublic?: number
): void {
	if (name !== undefined || comment !== undefined || isPublic !== undefined) {
		const updates: string[] = ["updated_at = datetime('now')"];
		const params: any[] = [];
		if (name !== undefined) {
			updates.push('name = ?');
			params.push(name);
		}
		if (comment !== undefined) {
			updates.push('comment = ?');
			params.push(comment);
		}
		if (isPublic !== undefined) {
			updates.push('is_public = ?');
			params.push(isPublic);
		}
		params.push(playlistId);
		db.prepare(`UPDATE playlists SET ${updates.join(', ')} WHERE id = ?`).run(...params);
	}

	if (trackIndicesToRemove && trackIndicesToRemove.length > 0) {
		const currentTracks = db.prepare(
			'SELECT id FROM playlist_tracks WHERE playlist_id = ? ORDER BY track_order ASC'
		).all(playlistId) as Array<{ id: number }>;

		// Subsonic indices are 0-based
		const idsToDelete = trackIndicesToRemove
			.map((idx) => currentTracks[idx]?.id)
			.filter(Boolean);

		if (idsToDelete.length > 0) {
			const placeholders = idsToDelete.map(() => '?').join(',');
			db.prepare(`DELETE FROM playlist_tracks WHERE id IN (${placeholders})`).run(...idsToDelete);
		}

		// Defragment track order
		const remaining = db.prepare(
			'SELECT id FROM playlist_tracks WHERE playlist_id = ? ORDER BY track_order ASC'
		).all(playlistId) as Array<{ id: number }>;
		const updateOrderStmt = db.prepare('UPDATE playlist_tracks SET track_order = ? WHERE id = ?');
		const tx = db.transaction(() => {
			remaining.forEach((item, idx) => {
				updateOrderStmt.run(idx + 1, item.id);
			});
		});
		tx();
	}

	if (trackIdsToAdd && trackIdsToAdd.length > 0) {
		const maxOrderRow = db.prepare(
			'SELECT COALESCE(MAX(track_order), 0) as max_order FROM playlist_tracks WHERE playlist_id = ?'
		).get(playlistId) as { max_order: number };
		let nextOrder = maxOrderRow.max_order + 1;

		const insertStmt = db.prepare(`
			INSERT INTO playlist_tracks (playlist_id, track_id, track_order)
			VALUES (?, ?, ?)
		`);
		const tx = db.transaction(() => {
			for (const tId of trackIdsToAdd) {
				insertStmt.run(playlistId, tId, nextOrder++);
			}
		});
		tx();
	}
}

export function replacePlaylistTracks(playlistId: number, trackIds: number[]): void {
	const tx = db.transaction(() => {
		db.prepare('DELETE FROM playlist_tracks WHERE playlist_id = ?').run(playlistId);
		if (trackIds.length > 0) {
			const insertStmt = db.prepare(`
				INSERT INTO playlist_tracks (playlist_id, track_id, track_order)
				VALUES (?, ?, ?)
			`);
			trackIds.forEach((tId, idx) => {
				insertStmt.run(playlistId, tId, idx + 1);
			});
		}
		db.prepare("UPDATE playlists SET updated_at = datetime('now') WHERE id = ?").run(playlistId);
	});
	tx();
}

export function removePlaylistTrack(playlistId: number, trackId?: number, trackIndex?: number): void {
	if (trackIndex !== undefined) {
		const tracks = db.prepare(
			'SELECT id FROM playlist_tracks WHERE playlist_id = ? ORDER BY track_order ASC'
		).all(playlistId) as Array<{ id: number }>;
		if (tracks[trackIndex]) {
			db.prepare('DELETE FROM playlist_tracks WHERE id = ?').run(tracks[trackIndex].id);
		}
	} else if (trackId !== undefined) {
		// Delete the first occurrence of this track in the playlist
		const row = db.prepare(
			'SELECT id FROM playlist_tracks WHERE playlist_id = ? AND track_id = ? ORDER BY track_order ASC LIMIT 1'
		).get(playlistId, trackId) as { id: number } | undefined;
		if (row) {
			db.prepare('DELETE FROM playlist_tracks WHERE id = ?').run(row.id);
		}
	}

	// Defragment track_order
	const remaining = db.prepare(
		'SELECT id FROM playlist_tracks WHERE playlist_id = ? ORDER BY track_order ASC'
	).all(playlistId) as Array<{ id: number }>;
	const updateStmt = db.prepare('UPDATE playlist_tracks SET track_order = ? WHERE id = ?');
	const tx = db.transaction(() => {
		remaining.forEach((item, idx) => {
			updateStmt.run(idx + 1, item.id);
		});
		db.prepare("UPDATE playlists SET updated_at = datetime('now') WHERE id = ?").run(playlistId);
	});
	tx();
}

export function deletePlaylist(playlistId: number): void {
	db.prepare('DELETE FROM playlists WHERE id = ?').run(playlistId);
}

export function getDistinctArtists(): Array<{ name: string; album_count: number }> {
	return db.prepare(`
		SELECT artist as name, COUNT(id) as album_count
		FROM albums
		WHERE artist IS NOT NULL AND TRIM(artist) != ''
		GROUP BY artist
		ORDER BY artist COLLATE NOCASE ASC
	`).all() as any;
}

export function getAlbumsByArtist(artist: string): Album[] {
	return db.prepare(`
		SELECT a.*, (SELECT COUNT(*) FROM tracks WHERE album_id = a.id) as track_count
		FROM albums a
		WHERE a.artist = ?
		ORDER BY a.release_year DESC, a.title COLLATE NOCASE ASC
	`).all(artist) as Album[];
}

export function getArtistMetadata(artistName: string): ArtistMetadata | null {
	return db.prepare(`
		SELECT * FROM artist_metadata
		WHERE LOWER(TRIM(name)) = LOWER(TRIM(?))
	`).get(artistName) as ArtistMetadata | null;
}

export function upsertArtistMetadata(metadata: Partial<ArtistMetadata> & { name: string }): void {
	const existing = getArtistMetadata(metadata.name);
	const now = new Date().toISOString();
	if (existing) {
		const nextMbId = metadata.musicbrainz_id !== undefined ? metadata.musicbrainz_id : existing.musicbrainz_id;
		const nextDisambig = metadata.disambiguation !== undefined ? metadata.disambiguation : existing.disambiguation;
		const nextBio = metadata.biography !== undefined ? metadata.biography : existing.biography;
		const nextImgUrl = metadata.image_url !== undefined ? metadata.image_url : existing.image_url;
		const nextImgDisk = metadata.image_disk_path !== undefined ? metadata.image_disk_path : existing.image_disk_path;
		const nextLastFm = metadata.lastfm_url !== undefined ? metadata.lastfm_url : existing.lastfm_url;
		const nextSimilar = metadata.similar_artists !== undefined ? metadata.similar_artists : existing.similar_artists;

		db.prepare(`
			UPDATE artist_metadata
			SET musicbrainz_id = ?,
			    disambiguation = ?,
			    biography = ?,
			    image_url = ?,
			    image_disk_path = ?,
			    lastfm_url = ?,
			    similar_artists = ?,
			    updated_at = ?
			WHERE id = ?
		`).run(
			nextMbId ?? null,
			nextDisambig ?? null,
			nextBio ?? null,
			nextImgUrl ?? null,
			nextImgDisk ?? null,
			nextLastFm ?? null,
			nextSimilar ?? null,
			now,
			existing.id
		);
	} else {
		const id = metadata.id || `art_${Buffer.from(metadata.name.trim(), 'utf8').toString('hex')}`;
		db.prepare(`
			INSERT OR REPLACE INTO artist_metadata (
				id, name, musicbrainz_id, disambiguation, biography,
				image_url, image_disk_path, lastfm_url, similar_artists, updated_at
			) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
		`).run(
			id,
			metadata.name.trim(),
			metadata.musicbrainz_id ?? null,
			metadata.disambiguation ?? null,
			metadata.biography ?? null,
			metadata.image_url ?? null,
			metadata.image_disk_path ?? null,
			metadata.lastfm_url ?? null,
			metadata.similar_artists ?? null,
			now
		);
	}
}

export function findSimilarArtistsInLibrary(artistName: string, limit: number = 20): Array<{ name: string; album_count: number }> {
	const artistGenres = db.prepare(`
		SELECT DISTINCT genre FROM albums
		WHERE artist = ? AND genre IS NOT NULL AND TRIM(genre) != ''
	`).all(artistName) as Array<{ genre: string }>;

	if (artistGenres.length === 0) {
		return db.prepare(`
			SELECT artist as name, COUNT(id) as album_count
			FROM albums
			WHERE artist IS NOT NULL AND TRIM(artist) != '' AND artist != ?
			GROUP BY artist
			ORDER BY album_count DESC, artist COLLATE NOCASE ASC
			LIMIT ?
		`).all(artistName, limit) as any;
	}

	const genres = artistGenres.map((g) => g.genre);
	const placeholders = genres.map(() => '?').join(',');

	return db.prepare(`
		SELECT artist as name, COUNT(id) as album_count
		FROM albums
		WHERE artist IS NOT NULL AND TRIM(artist) != '' AND artist != ? AND genre IN (${placeholders})
		GROUP BY artist
		ORDER BY album_count DESC, artist COLLATE NOCASE ASC
		LIMIT ?
	`).all(artistName, ...genres, limit) as any;
}

export function getRandomTracks(limit: number, genre?: string): Track[] {
	let query = `
		SELECT t.*, a.title as album_title, a.artist as album_artist, a.cover_url as album_cover_url, a.release_year as album_year
		FROM tracks t
		JOIN albums a ON t.album_id = a.id
		WHERE (t.is_missing = 0 OR t.is_missing IS NULL) AND t.file_path IS NOT NULL
	`;
	const params: any[] = [];
	if (genre && genre.trim()) {
		query += ` AND a.genre = ? `;
		params.push(genre.trim());
	}
	query += ` ORDER BY RANDOM() LIMIT ? `;
	params.push(Math.min(limit, 500));
	return db.prepare(query).all(...params) as Track[];
}

export function getAlbumList(
	type: string,
	size: number,
	offset: number = 0,
	genre?: string
): Album[] {
	const limit = Math.min(Math.max(1, size), 500);
	let orderBy = 'a.title COLLATE NOCASE ASC';

	let whereClause = '';
	const params: any[] = [];

	switch (type) {
		case 'random':
			orderBy = 'RANDOM()';
			break;
		case 'newest':
			orderBy = 'a.created_at DESC, a.id DESC';
			break;
		case 'highest':
		case 'frequent':
			orderBy = '(SELECT COALESCE(SUM(play_count), 0) FROM tracks WHERE album_id = a.id) DESC, a.title COLLATE NOCASE ASC';
			break;
		case 'recent':
			orderBy = '(SELECT MAX(last_played_at) FROM tracks WHERE album_id = a.id) DESC, a.updated_at DESC';
			break;
		case 'byName':
		case 'alphabeticalByName':
			orderBy = 'a.title COLLATE NOCASE ASC';
			break;
		case 'byArtist':
		case 'alphabeticalByArtist':
			orderBy = 'a.artist COLLATE NOCASE ASC, a.release_year DESC';
			break;
		case 'starred':
			whereClause = "WHERE a.id IN (SELECT item_id FROM starred_items WHERE item_type = 'album')";
			orderBy = 'a.title COLLATE NOCASE ASC';
			break;
		case 'byYear':
			orderBy = 'a.release_year DESC, a.title COLLATE NOCASE ASC';
			break;
		case 'byGenre':
			orderBy = 'a.genre COLLATE NOCASE ASC, a.title COLLATE NOCASE ASC';
			break;
	}

	if (genre && genre.trim()) {
		whereClause = whereClause ? `${whereClause} AND a.genre = ?` : 'WHERE a.genre = ?';
		params.push(genre.trim());
	}

	const sql = `
		SELECT a.*, (SELECT COUNT(*) FROM tracks WHERE album_id = a.id) as track_count
		FROM albums a
		${whereClause}
		ORDER BY ${orderBy}
		LIMIT ? OFFSET ?
	`;
	params.push(limit, offset);

	return db.prepare(sql).all(...params) as Album[];
}

export function getAllGenres(): Array<{ genre: string; album_count: number; song_count: number }> {
	return db.prepare(`
		SELECT a.genre,
			COUNT(DISTINCT a.id) as album_count,
			COUNT(t.id) as song_count
		FROM albums a
		JOIN tracks t ON a.id = t.album_id
		WHERE a.genre IS NOT NULL AND TRIM(a.genre) != ''
		GROUP BY a.genre
		ORDER BY a.genre COLLATE NOCASE ASC
	`).all() as any;
}

export function getAllTracksPaged(offset: number = 0, limit: number = 500): Track[] {
	const cappedLimit = Math.min(Math.max(1, limit), 1000);
	return db.prepare(`
		SELECT t.*, a.title as album_title, a.artist as album_artist, a.cover_url as album_cover_url, a.release_year as album_year, a.genre as album_genre
		FROM tracks t
		JOIN albums a ON t.album_id = a.id
		WHERE (t.is_missing = 0 OR t.is_missing IS NULL) AND t.file_path IS NOT NULL
		ORDER BY t.album_id ASC, t.disc_number ASC, t.track_number ASC
		LIMIT ? OFFSET ?
	`).all(cappedLimit, Math.max(0, offset)) as Track[];
}

export function getTracksByGenre(genre: string, offset: number = 0, limit: number = 500): Track[] {
	const cappedLimit = Math.min(Math.max(1, limit), 1000);
	return db.prepare(`
		SELECT t.*, a.title as album_title, a.artist as album_artist, a.cover_url as album_cover_url, a.release_year as album_year, a.genre as album_genre
		FROM tracks t
		JOIN albums a ON t.album_id = a.id
		WHERE a.genre = ? AND (t.is_missing = 0 OR t.is_missing IS NULL) AND t.file_path IS NOT NULL
		ORDER BY a.title COLLATE NOCASE ASC, t.track_number ASC
		LIMIT ? OFFSET ?
	`).all(genre.trim(), cappedLimit, Math.max(0, offset)) as Track[];
}

export function getTopTracksByArtist(artist: string, limit: number = 20): Track[] {
	const cappedLimit = Math.min(Math.max(1, limit), 200);
	return db.prepare(`
		SELECT t.*, a.title as album_title, a.artist as album_artist, a.cover_url as album_cover_url, a.release_year as album_year, a.genre as album_genre
		FROM tracks t
		JOIN albums a ON t.album_id = a.id
		WHERE (t.artist = ? OR t.artist LIKE ? OR a.artist = ?) AND (t.is_missing = 0 OR t.is_missing IS NULL) AND t.file_path IS NOT NULL
		ORDER BY t.play_count DESC, t.id ASC
		LIMIT ?
	`).all(artist, `%${artist}%`, artist, cappedLimit) as Track[];
}

export function getPlayQueue(userId: number): { current: number | null; position: number; changed: string; trackIds: number[] } | null {
	const row = db.prepare('SELECT current_track_id, position, changed_at, track_ids FROM play_queues WHERE user_id = ?').get(userId) as any;
	if (!row) return null;
	let trackIds: number[] = [];
	try {
		trackIds = JSON.parse(row.track_ids || '[]');
	} catch {}
	return {
		current: row.current_track_id,
		position: row.position || 0,
		changed: row.changed_at,
		trackIds
	};
}

export function savePlayQueue(userId: number, currentTrackId: number | null, position: number, trackIds: number[]) {
	const now = new Date().toISOString();
	db.prepare(`
		INSERT INTO play_queues (user_id, current_track_id, position, track_ids, changed_at)
		VALUES (?, ?, ?, ?, ?)
		ON CONFLICT(user_id) DO UPDATE SET
			current_track_id = excluded.current_track_id,
			position = excluded.position,
			track_ids = excluded.track_ids,
			changed_at = excluded.changed_at
	`).run(userId, currentTrackId, position, JSON.stringify(trackIds), now);
}

export function getInternetRadioStations(): InternetRadioStation[] {
	return db.prepare('SELECT * FROM internet_radio_stations ORDER BY name ASC').all() as InternetRadioStation[];
}

export function createInternetRadioStation(name: string, streamUrl: string, homePageUrl?: string | null): InternetRadioStation {
	const info = db.prepare('INSERT INTO internet_radio_stations (name, stream_url, home_page_url) VALUES (?, ?, ?)').run(
		name.trim(),
		streamUrl.trim(),
		homePageUrl?.trim() || null
	);
	return db.prepare('SELECT * FROM internet_radio_stations WHERE id = ?').get(info.lastInsertRowid) as InternetRadioStation;
}

export function updateInternetRadioStation(id: number, name: string, streamUrl: string, homePageUrl?: string | null): boolean {
	const info = db.prepare('UPDATE internet_radio_stations SET name = ?, stream_url = ?, home_page_url = ? WHERE id = ?').run(
		name.trim(),
		streamUrl.trim(),
		homePageUrl?.trim() || null,
		id
	);
	return info.changes > 0;
}

export function deleteInternetRadioStation(id: number): boolean {
	const info = db.prepare('DELETE FROM internet_radio_stations WHERE id = ?').run(id);
	return info.changes > 0;
}

function normalizeMergeText(str: string | null | undefined): string {
	return normalizeString(str);
}

/**
 * Determine if two tracks represent the exact same song
 * (Matches by file_path or normalized title / fuzzy similarity, NEVER purely by track number)
 */
export function areTracksSameSong(
	trA: { title: string; file_path?: string | null; duration_ms?: number | null },
	trB: { title: string; file_path?: string | null; duration_ms?: number | null }
): boolean {
	if (trA.file_path && trB.file_path && path.resolve(trA.file_path) === path.resolve(trB.file_path)) {
		return true;
	}

	const normA = normalizeString(trA.title);
	const normB = normalizeString(trB.title);
	if (!normA || !normB) return false;

	if (normA === normB) {
		return true;
	}

	const sim = computeStringSimilarity(normA, normB);
	if (sim >= 0.88) {
		if (trA.duration_ms && trB.duration_ms) {
			return Math.abs(trA.duration_ms - trB.duration_ms) <= 6000;
		}
		return true;
	}

	return false;
}

function getFormatQualityScore(format?: AudioFormat | null, quality?: QualityRating | null, bitrate?: number | null): number {
	let score = 0;
	if (format === 'FLAC' || format === 'ALAC' || format === 'WAV' || format === 'AIFF') {
		score += 1000;
	} else if (format === 'MP3_320' || format === 'MP3_V0' || format === 'AAC_256') {
		score += 500;
	} else if (format === 'OGG' || format === 'MP3_192') {
		score += 300;
	} else if (format === 'MP3_128') {
		score += 150;
	} else {
		score += 200;
	}

	if (quality === 'perfect') score += 400;
	else if (quality === 'good') score += 300;
	else if (quality === 'acceptable') score += 200;
	else if (quality === 'needs_upgrade') score += 50;
	else if (quality === 'bad') score += 10;

	if (bitrate && bitrate > 0) {
		score += Math.min(300, Math.round(bitrate / 10));
	}
	return score;
}

/**
 * Merges / upgrades scanned tracks from disk into an existing Vault album.
 * Matches tracks by file_path, (disc_number, track_number), or normalized title,
 * upgrading audio fidelity, file paths, and lyrics while preserving track IDs,
 * play counts, playlists, and manual verification state.
 */
export function mergeScannedTracksIntoVaultAlbum(
	targetAlbumId: number,
	scannedTracks: ScannedTrack[],
	options?: {
		overwriteTags?: boolean;
		sourceAlbumId?: number | null;
		coverUrl?: string | null;
		musicbrainzId?: string | null;
	}
): {
	album: Album;
	tracks: Track[];
	upgradedCount: number;
	addedCount: number;
} | null {
	const targetRes = getAlbumWithTracks(targetAlbumId);
	if (!targetRes) return null;

	const rules = getAlbumFixerRules(targetAlbumId);
	let upgradedCount = 0;
	let addedCount = 0;

	const tx = db.transaction(() => {
		// If sourceAlbumId is also in Vault and distinct from targetAlbumId, merge it first
		if (options?.sourceAlbumId && options.sourceAlbumId !== targetAlbumId) {
			const srcExists = db.prepare('SELECT id FROM albums WHERE id = ?').get(options.sourceAlbumId);
			if (srcExists) {
				mergeVaultAlbums(targetAlbumId, options.sourceAlbumId);
			}
		}

		// Re-fetch current tracks in target album
		const currentTracks = db
			.prepare('SELECT * FROM tracks WHERE album_id = ? ORDER BY disc_number ASC, track_number ASC, id ASC')
			.all(targetAlbumId) as Track[];

		const matchedDbIds = new Set<number>();

		const updateStmt = db.prepare(`
			UPDATE tracks SET
				disc_number = ?,
				track_number = ?,
				title = ?,
				artist = ?,
				duration_ms = COALESCE(?, duration_ms),
				format = ?,
				bitrate_kbps = ?,
				sample_rate = ?,
				bits_per_sample = ?,
				quality_rating = ?,
				censorship = ?,
				lyrics = ?,
				lyrics_text = COALESCE(?, lyrics_text),
				file_path = ?,
				is_missing = 0,
				needs_attention = ?,
				notes = ?,
				updated_at = datetime('now')
			WHERE id = ?
		`);

		for (const st of scannedTracks) {
			const normStTitle = normalizeMergeText(st.title);
			const stDisc = st.disc_number || 1;
			const stNum = st.track_number || 1;

			// 1. Match by exact file_path
			let match = currentTracks.find(
				(dt) => !matchedDbIds.has(dt.id) && dt.file_path && path.resolve(dt.file_path) === path.resolve(st.file_path)
			);

			// 2. Match by exact song identity (never match different songs purely by track number)
			if (!match) {
				match = currentTracks.find(
					(dt) => !matchedDbIds.has(dt.id) && areTracksSameSong(dt, st)
				);
			}

			if (match) {
				matchedDbIds.add(match.id);

				const useNewTags = Boolean(options?.overwriteTags || match.is_missing === 1);
				const newTitle = useNewTags && st.title ? st.title.trim() : match.title;
				const newArtist = useNewTags
					? (st.artist && st.artist !== targetRes.album.artist ? st.artist.trim() : match.artist)
					: (match.artist || (st.artist && st.artist !== targetRes.album.artist ? st.artist.trim() : null));
				const newDisc = useNewTags ? stDisc : (match.disc_number || stDisc);
				const newNum = useNewTags ? stNum : (match.track_number || stNum);

				const newFormat = st.format || match.format;
				const newQuality = st.quality_rating || match.quality_rating;
				const newCensorship =
					st.censorship && st.censorship !== 'unknown'
						? st.censorship
						: match.censorship && match.censorship !== 'unknown'
							? match.censorship
							: 'unknown';
				const newLyrics: LyricsStatus =
					st.lyrics && st.lyrics !== 'missing'
						? st.lyrics
						: match.lyrics && match.lyrics !== 'missing'
							? match.lyrics
							: 'missing';
				const newLyricsText = st.lyrics_content || match.lyrics_text || null;

				const needsAtt = computeNeedsAttention(
					newQuality,
					newCensorship,
					newLyrics,
					newFormat,
					rules,
					0
				);

				updateStmt.run(
					newDisc,
					newNum,
					newTitle,
					newArtist,
					st.duration_ms,
					newFormat,
					st.bitrate_kbps ?? match.bitrate_kbps ?? null,
					st.sample_rate ?? match.sample_rate ?? null,
					st.bits_per_sample ?? match.bits_per_sample ?? null,
					newQuality,
					newCensorship,
					newLyrics,
					newLyricsText,
					st.file_path,
					needsAtt,
					`Upgraded/merged from: ${path.basename(st.file_path)}`,
					match.id
				);
				upgradedCount++;
			} else {
				// New track to add: ensure non-colliding track number on target disc
				const usedNumbers = new Set(
					currentTracks.filter((ct) => (ct.disc_number || 1) === stDisc).map((ct) => ct.track_number)
				);
				let finalNum = stNum;
				if (usedNumbers.has(finalNum)) {
					let n = 1;
					while (usedNumbers.has(n)) n++;
					finalNum = n;
				}
				usedNumbers.add(finalNum);

				addTrackToAlbum(targetAlbumId, {
					disc_number: stDisc,
					track_number: finalNum,
					title: st.title,
					artist: st.artist !== targetRes.album.artist ? st.artist : null,
					duration_ms: st.duration_ms,
					format: st.format,
					bitrate_kbps: st.bitrate_kbps,
					sample_rate: st.sample_rate,
					bits_per_sample: st.bits_per_sample,
					quality_rating: st.quality_rating,
					censorship: st.censorship,
					lyrics: st.lyrics,
					file_path: st.file_path,
					lyrics_text: st.lyrics_content ?? null,
					notes: `Imported via album merge: ${path.basename(st.file_path)}`
				});
				addedCount++;
			}
		}

		// Clean up any leftover duplicate rows in targetAlbumId that had the same (disc, track_number)
		// as a matched track when their old file_path no longer exists on disk
		for (const dt of currentTracks) {
			if (matchedDbIds.has(dt.id)) continue;
			const hasUpgradedSibling = currentTracks.some(
				(other) =>
					matchedDbIds.has(other.id) &&
					(other.disc_number || 1) === (dt.disc_number || 1) &&
					other.track_number === dt.track_number
			);
			if (hasUpgradedSibling && (!dt.file_path || !fs.existsSync(dt.file_path))) {
				db.prepare('DELETE FROM tracks WHERE id = ?').run(dt.id);
			}
		}

		// Update album media_type / cover / mbid if improved
		const allTargetTracks = db
			.prepare('SELECT format FROM tracks WHERE album_id = ?')
			.all(targetAlbumId) as Array<{ format: AudioFormat }>;
		const hasLossless = allTargetTracks.some((t) => t.format === 'FLAC' || t.format === 'ALAC');

		const albumUpdates: string[] = ["updated_at = datetime('now')"];
		const albumParams: any[] = [];
		if (hasLossless && targetRes.album.media_type !== 'FLAC Digital') {
			albumUpdates.push("media_type = 'FLAC Digital'");
		}
		if (options?.coverUrl && !targetRes.album.cover_url) {
			albumUpdates.push('cover_url = ?');
			albumParams.push(options.coverUrl);
		}
		if (options?.musicbrainzId && !targetRes.album.musicbrainz_id) {
			albumUpdates.push('musicbrainz_id = ?');
			albumParams.push(options.musicbrainzId);
		}
		albumParams.push(targetAlbumId);
		db.prepare(`UPDATE albums SET ${albumUpdates.join(', ')} WHERE id = ?`).run(...albumParams);
	});

	tx();

	const updated = getAlbumWithTracks(targetAlbumId);
	if (!updated) return null;

	return {
		album: updated.album,
		tracks: updated.tracks,
		upgradedCount,
		addedCount
	};
}

export interface MergeTrackItem {
	id: string;
	primary_track_id?: number | null;
	secondary_track_id?: number | null;
	title: string;
	artist: string;
	disc_number: number;
	track_number: number;
	duration_ms: number | null;
	format: AudioFormat;
	bitrate_kbps: number | null;
	quality_rating: QualityRating;
	lyrics: LyricsStatus;
	action: 'keep' | 'add' | 'upgrade' | 'duplicate_skip';
	action_label: string;
	source: 'primary' | 'secondary';
	source_album_title: string;
	source_file_path: string | null;
	upgrade_reason?: string | null;
	selected: boolean;
}

export interface MergePreviewResult {
	targetAlbum: Album;
	sourceAlbum: Album;
	tracks: MergeTrackItem[];
	summary: {
		existingCount: number;
		addedCount: number;
		upgradedCount: number;
		skippedCount: number;
		totalFinalCount: number;
	};
}

export interface MergeCustomTrackInput {
	id: string;
	primary_track_id?: number | null;
	secondary_track_id?: number | null;
	disc_number: number;
	track_number: number;
	action: 'keep' | 'add' | 'upgrade' | 'duplicate_skip';
	selected: boolean;
}

/**
 * Computes an exact preview of what will happen when sourceAlbumId is merged into targetAlbumId.
 * Identifies duplicate songs to upgrade and new songs to add, with non-colliding track numbers.
 */
export function previewVaultAlbumsMerge(
	targetAlbumId: number,
	sourceAlbumId: number
): MergePreviewResult | null {
	if (targetAlbumId === sourceAlbumId) return null;

	const targetRes = getAlbumWithTracks(targetAlbumId);
	const sourceRes = getAlbumWithTracks(sourceAlbumId);
	if (!targetRes || !sourceRes) return null;

	const targetTracks = [...targetRes.tracks];
	const sourceTracks = [...sourceRes.tracks];

	const previewTracks: MergeTrackItem[] = [];
	const matchedTargetIds = new Set<number>();

	// 1. Initialize with all target album tracks as 'keep'
	for (const tgt of targetTracks) {
		previewTracks.push({
			id: `tgt_${tgt.id}`,
			primary_track_id: tgt.id,
			title: tgt.title,
			artist: tgt.artist || targetRes.album.artist,
			disc_number: tgt.disc_number || 1,
			track_number: tgt.track_number,
			duration_ms: tgt.duration_ms,
			format: tgt.format,
			bitrate_kbps: tgt.bitrate_kbps ?? null,
			quality_rating: tgt.quality_rating,
			lyrics: tgt.lyrics,
			action: 'keep',
			action_label: 'Keep Existing Track',
			source: 'primary',
			source_album_title: targetRes.album.title,
			source_file_path: tgt.file_path ?? null,
			selected: true
		});
	}

	// 2. Iterate source tracks: match duplicates (upgrades/skips) or new tracks to add
	for (const srcTr of sourceTracks) {
		const matchedTgt = targetTracks.find(
			(dt) => !matchedTargetIds.has(dt.id) && areTracksSameSong(dt, srcTr)
		);

		if (matchedTgt) {
			matchedTargetIds.add(matchedTgt.id);

			const srcExists = Boolean(srcTr.file_path && fs.existsSync(srcTr.file_path));
			const tgtExists = Boolean(matchedTgt.file_path && fs.existsSync(matchedTgt.file_path));

			const srcScore = getFormatQualityScore(srcTr.format, srcTr.quality_rating, srcTr.bitrate_kbps);
			const tgtScore = getFormatQualityScore(matchedTgt.format, matchedTgt.quality_rating, matchedTgt.bitrate_kbps);

			const preferSourceAudio =
				(matchedTgt.is_missing === 1 && srcTr.is_missing !== 1) ||
				(!tgtExists && srcExists) ||
				(srcTr.is_missing !== 1 && srcScore > tgtScore);

			const tgtIndex = previewTracks.findIndex((pt) => pt.primary_track_id === matchedTgt.id);
			if (tgtIndex !== -1) {
				if (preferSourceAudio) {
					const reason = `${srcTr.format} (${srcTr.bitrate_kbps ? `${srcTr.bitrate_kbps} kbps` : srcTr.quality_rating}) replaces ${matchedTgt.format} (${matchedTgt.bitrate_kbps ? `${matchedTgt.bitrate_kbps} kbps` : matchedTgt.quality_rating})`;
					previewTracks[tgtIndex] = {
						...previewTracks[tgtIndex],
						secondary_track_id: srcTr.id,
						duration_ms: srcTr.duration_ms ?? previewTracks[tgtIndex].duration_ms,
						format: srcTr.format,
						bitrate_kbps: (srcTr.bitrate_kbps ?? previewTracks[tgtIndex].bitrate_kbps) ?? null,
						quality_rating: srcTr.quality_rating,
						lyrics: srcTr.lyrics !== 'missing' ? srcTr.lyrics : previewTracks[tgtIndex].lyrics,
						action: 'upgrade',
						action_label: 'Upgrade Quality',
						upgrade_reason: reason,
						source_file_path: srcTr.file_path ?? null,
						source: 'secondary'
					};
				} else {
					previewTracks.push({
						id: `src_dup_${srcTr.id}`,
						secondary_track_id: srcTr.id,
						primary_track_id: matchedTgt.id,
						title: srcTr.title,
						artist: srcTr.artist || sourceRes.album.artist,
						disc_number: srcTr.disc_number || 1,
						track_number: srcTr.track_number,
						duration_ms: srcTr.duration_ms,
						format: srcTr.format,
						bitrate_kbps: srcTr.bitrate_kbps ?? null,
						quality_rating: srcTr.quality_rating,
						lyrics: srcTr.lyrics,
						action: 'duplicate_skip',
						action_label: 'Duplicate (Skip)',
						upgrade_reason: `Primary track has equal or higher audio fidelity (${matchedTgt.format})`,
						source: 'secondary',
						source_album_title: sourceRes.album.title,
						source_file_path: srcTr.file_path ?? null,
						selected: false
					});
				}
			}
		} else {
			// Brand new track from secondary album (e.g. Venom on Kamikaze)
			const srcDisc = srcTr.disc_number || 1;
			const usedNumbers = new Set(
				previewTracks
					.filter((pt) => pt.disc_number === srcDisc && pt.action !== 'duplicate_skip')
					.map((pt) => pt.track_number)
			);

			let finalTrackNum = srcTr.track_number || 1;
			if (usedNumbers.has(finalTrackNum)) {
				let n = 1;
				while (usedNumbers.has(n)) n++;
				finalTrackNum = n;
			}

			previewTracks.push({
				id: `src_new_${srcTr.id}`,
				secondary_track_id: srcTr.id,
				title: srcTr.title,
				artist: srcTr.artist || sourceRes.album.artist,
				disc_number: srcDisc,
				track_number: finalTrackNum,
				duration_ms: srcTr.duration_ms,
				format: srcTr.format,
				bitrate_kbps: srcTr.bitrate_kbps ?? null,
				quality_rating: srcTr.quality_rating,
				lyrics: srcTr.lyrics,
				action: 'add',
				action_label: '+ Add Song',
				source: 'secondary',
				source_album_title: sourceRes.album.title,
				source_file_path: srcTr.file_path ?? null,
				selected: true
			});
		}
	}

	// Sort: Active tracks by disc then track number, skipped duplicates at bottom
	previewTracks.sort((a, b) => {
		if (a.action === 'duplicate_skip' && b.action !== 'duplicate_skip') return 1;
		if (b.action === 'duplicate_skip' && a.action !== 'duplicate_skip') return -1;
		if (a.disc_number !== b.disc_number) return a.disc_number - b.disc_number;
		return a.track_number - b.track_number;
	});

	const existingCount = previewTracks.filter((t) => t.action === 'keep' && t.selected).length;
	const addedCount = previewTracks.filter((t) => t.action === 'add' && t.selected).length;
	const upgradedCount = previewTracks.filter((t) => t.action === 'upgrade' && t.selected).length;
	const skippedCount = previewTracks.filter((t) => t.action === 'duplicate_skip' || !t.selected).length;
	const totalFinalCount = previewTracks.filter((t) => t.selected).length;

	return {
		targetAlbum: targetRes.album,
		sourceAlbum: sourceRes.album,
		tracks: previewTracks,
		summary: {
			existingCount,
			addedCount,
			upgradedCount,
			skippedCount,
			totalFinalCount
		}
	};
}

/**
 * Merges sourceAlbumId into targetAlbumId inside the Vault database.
 * Preserves all unique songs from both albums (renumbering non-colliding tracks),
 * upgrades duplicate songs with better audio fidelity, preserves playlists & play counts,
 * and deletes sourceAlbumId.
 */
export function mergeVaultAlbums(
	targetAlbumId: number,
	sourceAlbumId: number,
	options: {
		keepMetadataFrom?: 'primary' | 'secondary';
		customTracks?: MergeCustomTrackInput[];
	} = {}
): {
	album: Album;
	tracks: Track[];
	mergedCount: number;
	addedCount: number;
	upgradedCount: number;
} | null {
	if (targetAlbumId === sourceAlbumId) {
		const res = getAlbumWithTracks(targetAlbumId);
		return res ? { ...res, mergedCount: 0, addedCount: 0, upgradedCount: 0 } : null;
	}

	const targetRes = getAlbumWithTracks(targetAlbumId);
	const sourceRes = getAlbumWithTracks(sourceAlbumId);
	if (!targetRes || !sourceRes) return null;

	const rules = getAlbumFixerRules(targetAlbumId);
	let mergedCount = 0;
	let addedCount = 0;
	let upgradedCount = 0;

	const tx = db.transaction(() => {
		if (options.customTracks && Array.isArray(options.customTracks) && options.customTracks.length > 0) {
			// User provided custom track table review
			for (const item of options.customTracks) {
				if (!item.selected) continue;

				if (item.action === 'add' && item.secondary_track_id) {
					db.prepare(`
						UPDATE tracks SET
							album_id = ?,
							disc_number = ?,
							track_number = ?,
							updated_at = datetime('now')
						WHERE id = ?
					`).run(targetAlbumId, item.disc_number, item.track_number, item.secondary_track_id);
					addedCount++;
					mergedCount++;
				} else if (item.action === 'upgrade' && item.primary_track_id && item.secondary_track_id) {
					const srcTr = sourceRes.tracks.find((t) => t.id === item.secondary_track_id);
					const tgtTr = targetRes.tracks.find((t) => t.id === item.primary_track_id);
					if (srcTr && tgtTr) {
						const isMissing = srcTr.file_path ? 0 : tgtTr.is_missing;
						const combinedChecked = Math.max(tgtTr.manually_checked || 0, srcTr.manually_checked || 0);
						const combinedPlays = (tgtTr.play_count || 0) + (srcTr.play_count || 0);
						const bestLyrics = srcTr.lyrics !== 'missing' ? srcTr.lyrics : tgtTr.lyrics;
						const bestLyricsText = srcTr.lyrics_text || tgtTr.lyrics_text || null;
						const needsAtt = computeNeedsAttention(
							srcTr.quality_rating,
							srcTr.censorship,
							bestLyrics,
							srcTr.format,
							rules,
							isMissing
						);

						db.prepare(`
							UPDATE tracks SET
								disc_number = ?,
								track_number = ?,
								duration_ms = COALESCE(?, duration_ms),
								format = ?,
								bitrate_kbps = ?,
								sample_rate = ?,
								bits_per_sample = ?,
								quality_rating = ?,
								censorship = ?,
								lyrics = ?,
								lyrics_text = ?,
								file_path = ?,
								is_missing = ?,
								manually_checked = ?,
								play_count = ?,
								needs_attention = ?,
								updated_at = datetime('now')
							WHERE id = ?
						`).run(
							item.disc_number,
							item.track_number,
							srcTr.duration_ms,
							srcTr.format,
							srcTr.bitrate_kbps,
							srcTr.sample_rate,
							srcTr.bits_per_sample,
							srcTr.quality_rating,
							srcTr.censorship,
							bestLyrics,
							bestLyricsText,
							srcTr.file_path,
							isMissing,
							combinedChecked,
							combinedPlays,
							needsAtt,
							tgtTr.id
						);

						// Re-link playlist tracks and starred items
						db.prepare('UPDATE playlist_tracks SET track_id = ? WHERE track_id = ?').run(tgtTr.id, srcTr.id);
						db.prepare(`
							UPDATE OR IGNORE starred_items
							SET item_id = ?
							WHERE item_type = 'track' AND item_id = ?
						`).run(tgtTr.id, srcTr.id);

						upgradedCount++;
						mergedCount++;
					}
				} else if (item.action === 'keep' && item.primary_track_id) {
					db.prepare(`
						UPDATE tracks SET
							disc_number = ?,
							track_number = ?,
							updated_at = datetime('now')
						WHERE id = ?
					`).run(item.disc_number, item.track_number, item.primary_track_id);
					mergedCount++;
				}
			}
		} else {
			// Automated fallback merge without custom track table
			const preview = previewVaultAlbumsMerge(targetAlbumId, sourceAlbumId);
			if (preview) {
				for (const item of preview.tracks) {
					if (!item.selected) continue;

					if (item.action === 'add' && item.secondary_track_id) {
						db.prepare(`
							UPDATE tracks SET
								album_id = ?,
								disc_number = ?,
								track_number = ?,
								updated_at = datetime('now')
							WHERE id = ?
						`).run(targetAlbumId, item.disc_number, item.track_number, item.secondary_track_id);
						addedCount++;
						mergedCount++;
					} else if (item.action === 'upgrade' && item.primary_track_id && item.secondary_track_id) {
						const srcTr = sourceRes.tracks.find((t) => t.id === item.secondary_track_id);
						const tgtTr = targetRes.tracks.find((t) => t.id === item.primary_track_id);
						if (srcTr && tgtTr) {
							const isMissing = srcTr.file_path ? 0 : tgtTr.is_missing;
							const combinedChecked = Math.max(tgtTr.manually_checked || 0, srcTr.manually_checked || 0);
							const combinedPlays = (tgtTr.play_count || 0) + (srcTr.play_count || 0);
							const bestLyrics = srcTr.lyrics !== 'missing' ? srcTr.lyrics : tgtTr.lyrics;
							const bestLyricsText = srcTr.lyrics_text || tgtTr.lyrics_text || null;
							const needsAtt = computeNeedsAttention(
								srcTr.quality_rating,
								srcTr.censorship,
								bestLyrics,
								srcTr.format,
								rules,
								isMissing
							);

							db.prepare(`
								UPDATE tracks SET
									disc_number = ?,
									track_number = ?,
									duration_ms = COALESCE(?, duration_ms),
									format = ?,
									bitrate_kbps = ?,
									sample_rate = ?,
									bits_per_sample = ?,
									quality_rating = ?,
									censorship = ?,
									lyrics = ?,
									lyrics_text = ?,
									file_path = ?,
									is_missing = ?,
									manually_checked = ?,
									play_count = ?,
									needs_attention = ?,
									updated_at = datetime('now')
								WHERE id = ?
							`).run(
								item.disc_number,
								item.track_number,
								srcTr.duration_ms,
								srcTr.format,
								srcTr.bitrate_kbps,
								srcTr.sample_rate,
								srcTr.bits_per_sample,
								srcTr.quality_rating,
								srcTr.censorship,
								bestLyrics,
								bestLyricsText,
								srcTr.file_path,
								isMissing,
								combinedChecked,
								combinedPlays,
								needsAtt,
								tgtTr.id
							);

							db.prepare('UPDATE playlist_tracks SET track_id = ? WHERE track_id = ?').run(tgtTr.id, srcTr.id);
							db.prepare(`
								UPDATE OR IGNORE starred_items
								SET item_id = ?
								WHERE item_type = 'track' AND item_id = ?
							`).run(tgtTr.id, srcTr.id);

							upgradedCount++;
							mergedCount++;
						}
					} else if (item.action === 'keep' && item.primary_track_id) {
						db.prepare(`
							UPDATE tracks SET
								disc_number = ?,
								track_number = ?,
								updated_at = datetime('now')
							WHERE id = ?
						`).run(item.disc_number, item.track_number, item.primary_track_id);
						mergedCount++;
					}
				}
			}
		}

		// Album-level metadata: Primary vs Secondary
		if (options.keepMetadataFrom === 'secondary') {
			db.prepare(`
				UPDATE albums SET
					title = ?,
					artist = ?,
					cover_url = ?,
					musicbrainz_id = ?,
					release_year = ?,
					genre = ?,
					media_type = ?,
					updated_at = datetime('now')
				WHERE id = ?
			`).run(
				sourceRes.album.title,
				sourceRes.album.artist,
				sourceRes.album.cover_url,
				sourceRes.album.musicbrainz_id,
				sourceRes.album.release_year,
				sourceRes.album.genre,
				sourceRes.album.media_type,
				targetAlbumId
			);
		} else {
			// Keep primary metadata, backfill nulls from secondary
			const newCover = targetRes.album.cover_url || sourceRes.album.cover_url || null;
			const newMbId = targetRes.album.musicbrainz_id || sourceRes.album.musicbrainz_id || null;
			const newYear = targetRes.album.release_year || sourceRes.album.release_year || null;
			const newGenre = targetRes.album.genre || sourceRes.album.genre || null;
			const newMediaType =
				targetRes.album.media_type === 'FLAC Digital' || sourceRes.album.media_type === 'FLAC Digital'
					? 'FLAC Digital'
					: targetRes.album.media_type || sourceRes.album.media_type;

			db.prepare(`
				UPDATE albums SET
					cover_url = ?,
					musicbrainz_id = ?,
					release_year = ?,
					genre = ?,
					media_type = ?,
					updated_at = datetime('now')
				WHERE id = ?
			`).run(newCover, newMbId, newYear, newGenre, newMediaType, targetAlbumId);
		}

		// Preserve album star if source was starred
		db.prepare(`
			UPDATE OR IGNORE starred_items
			SET item_id = ?
			WHERE item_type = 'album' AND item_id = ?
		`).run(targetAlbumId, sourceAlbumId);

		// Delete source album from database
		deleteAlbum(sourceAlbumId);
	});

	tx();

	const updated = getAlbumWithTracks(targetAlbumId);
	if (!updated) return null;

	return {
		album: updated.album,
		tracks: updated.tracks,
		mergedCount,
		addedCount,
		upgradedCount
	};
}

// ============================================================================
// USER LISTENING STATISTICS
// ============================================================================

export type StatsTimeRange = 'today' | '7d' | '30d' | 'year' | 'all';

export interface ListeningEventInput {
	userId: number;
	trackId: number;
	listenedMs: number;
	countedPlay?: boolean;
	completed?: boolean;
	skipped?: boolean;
	source?: 'web' | 'android' | 'subsonic';
	playedAt?: string | null;
}

export function recordListeningEvent(input: ListeningEventInput): boolean {
	const listenedMs = Math.max(0, Math.min(Math.round(input.listenedMs || 0), 30 * 60 * 1000));
	if (listenedMs < 1000 && !input.countedPlay && !input.completed && !input.skipped) {
		return false;
	}

	const trackRow = db
		.prepare(
			`SELECT t.id, t.album_id, t.title, COALESCE(NULLIF(TRIM(t.artist), ''), a.artist, 'Unknown Artist') as artist,
			        t.duration_ms, t.format, t.quality_rating, a.genre
			 FROM tracks t
			 LEFT JOIN albums a ON a.id = t.album_id
			 WHERE t.id = ?`
		)
		.get(input.trackId) as
		| {
				id: number;
				album_id: number;
				title: string;
				artist: string;
				duration_ms: number | null;
				format: string;
				quality_rating: string;
				genre: string | null;
		  }
		| undefined;

	if (!trackRow) return false;

	const countedPlay = input.countedPlay ? 1 : 0;
	const completed = input.completed ? 1 : 0;
	const skipped = input.skipped ? 1 : 0;
	const source =
		input.source === 'android' || input.source === 'subsonic' ? input.source : 'web';

	// Normalize playedAt to SQLite UTC 'YYYY-MM-DD HH:MM:SS' if provided, else now
	let playedAtSql: string | null = null;
	if (input.playedAt) {
		const parsed = new Date(input.playedAt);
		if (!Number.isNaN(parsed.getTime())) {
			playedAtSql = parsed.toISOString().replace('T', ' ').slice(0, 19);
		}
	}

	const tx = db.transaction(() => {
		const effectivePlayedAt = playedAtSql || new Date().toISOString().replace('T', ' ').slice(0, 19);

		// Coalesce consecutive delta flushes for the same (user, track) within 5 minutes
		// so a single play session doesn't create 10 duplicate rows in Recently Played
		const existingRecent = db
			.prepare(
				`SELECT id, played_at FROM listening_events
				 WHERE user_id = ? AND track_id = ?
				   AND ABS(strftime('%s', ?) - strftime('%s', played_at)) <= 300
				 ORDER BY id DESC
				 LIMIT 1`
			)
			.get(input.userId, trackRow.id, effectivePlayedAt) as { id: number; played_at: string } | undefined;

		if (existingRecent) {
			db.prepare(
				`UPDATE listening_events
				 SET listened_ms = listened_ms + ?,
				     completed = MAX(completed, ?),
				     counted_play = MAX(counted_play, ?),
				     skipped = CASE WHEN MAX(completed, ?) = 1 THEN 0 ELSE MAX(skipped, ?) END,
				     played_at = MAX(played_at, ?)
				 WHERE id = ?`
			).run(listenedMs, completed, countedPlay, completed, skipped, effectivePlayedAt, existingRecent.id);
		} else {
			db.prepare(
				`INSERT INTO listening_events (
					user_id, track_id, album_id, artist, genre, format, quality_rating,
					listened_ms, track_duration_ms, completed, counted_play, skipped, source, played_at
				) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
			).run(
				input.userId,
				trackRow.id,
				trackRow.album_id,
				trackRow.artist,
				trackRow.genre,
				trackRow.format,
				trackRow.quality_rating,
				listenedMs,
				trackRow.duration_ms,
				completed,
				countedPlay,
				skipped,
				source,
				effectivePlayedAt
			);
		}

		db.prepare(
			`INSERT INTO user_track_stats (
				user_id, track_id, total_listened_ms, play_count, completed_count, skip_count, last_played_at
			) VALUES (?, ?, ?, ?, ?, ?, COALESCE(?, datetime('now')))
			ON CONFLICT(user_id, track_id) DO UPDATE SET
				total_listened_ms = total_listened_ms + excluded.total_listened_ms,
				play_count = play_count + excluded.play_count,
				completed_count = completed_count + excluded.completed_count,
				skip_count = skip_count + excluded.skip_count,
				last_played_at = MAX(COALESCE(last_played_at, ''), excluded.last_played_at)`
		).run(input.userId, trackRow.id, listenedMs, countedPlay, completed, skipped, playedAtSql);

		if (countedPlay) {
			db.prepare(
				`UPDATE tracks SET play_count = play_count + 1, last_played_at = datetime('now') WHERE id = ?`
			).run(trackRow.id);
		}
	});

	tx();
	return true;
}

export function getUserTrackListeningMap(
	userId: number
): Record<number, { listenedMs: number; playCount: number }> {
	const rows = db
		.prepare(
			`SELECT track_id, total_listened_ms, play_count
			 FROM user_track_stats
			 WHERE user_id = ? AND (total_listened_ms > 0 OR play_count > 0)`
		)
		.all(userId) as Array<{ track_id: number; total_listened_ms: number; play_count: number }>;

	const map: Record<number, { listenedMs: number; playCount: number }> = {};
	for (const r of rows) {
		map[r.track_id] = { listenedMs: r.total_listened_ms, playCount: r.play_count };
	}
	return map;
}

function buildRangeWhereClause(range: StatsTimeRange, alias = 'le'): string {
	switch (range) {
		case 'today':
			return `date(${alias}.played_at) = date('now')`;
		case '7d':
			return `${alias}.played_at >= datetime('now', '-7 days')`;
		case '30d':
			return `${alias}.played_at >= datetime('now', '-30 days')`;
		case 'year':
			return `strftime('%Y', ${alias}.played_at) = strftime('%Y', 'now')`;
		case 'all':
		default:
			return '1 = 1';
	}
}

function computeStreaks(userId: number | null): { currentStreakDays: number; longestStreakDays: number } {
	const sql =
		userId !== null
			? `SELECT date(played_at) as d
			   FROM listening_events
			   WHERE user_id = ?
			   GROUP BY date(played_at)
			   HAVING SUM(listened_ms) >= 60000
			   ORDER BY d ASC`
			: `SELECT date(played_at) as d
			   FROM listening_events
			   GROUP BY date(played_at)
			   HAVING SUM(listened_ms) >= 60000
			   ORDER BY d ASC`;

	const rows = (userId !== null ? db.prepare(sql).all(userId) : db.prepare(sql).all()) as Array<{
		d: string;
	}>;
	if (rows.length === 0) return { currentStreakDays: 0, longestStreakDays: 0 };

	const dayNums = rows
		.map((r) => Math.floor(new Date(`${r.d}T00:00:00Z`).getTime() / 86400000))
		.filter((n) => Number.isFinite(n));

	let longest = 1;
	let run = 1;
	for (let i = 1; i < dayNums.length; i++) {
		if (dayNums[i] === dayNums[i - 1] + 1) {
			run++;
			if (run > longest) longest = run;
		} else if (dayNums[i] > dayNums[i - 1] + 1) {
			run = 1;
		}
	}

	const todayNum = Math.floor(Date.now() / 86400000);
	const lastDay = dayNums[dayNums.length - 1];
	let current = 0;
	if (lastDay === todayNum || lastDay === todayNum - 1) {
		current = 1;
		for (let i = dayNums.length - 2; i >= 0; i--) {
			if (dayNums[i] === dayNums[i + 1] - 1) {
				current++;
			} else {
				break;
			}
		}
	}

	return { currentStreakDays: current, longestStreakDays: longest };
}

export function getUserListeningStats(
	userId: number | null,
	range: StatsTimeRange = '30d',
	songQuery?: string,
	limit?: number
) {
	const safeLimit = limit ? Math.min(Math.max(Math.floor(limit), 10), 500) : null;
	const songsLimit = safeLimit ?? 50;
	const artistsLimit = safeLimit ?? 20;
	const albumsLimit = safeLimit ?? 20;
	const recentLimit = safeLimit ?? 30;
	const rangeClause = buildRangeWhereClause(range, 'le');
	const userClause = userId !== null ? 'le.user_id = ?' : '1 = 1';
	const baseParams: any[] = userId !== null ? [userId] : [];
	const whereSql = `${userClause} AND ${rangeClause}`;

	// 1. Overview totals
	const overview = db
		.prepare(
			`SELECT
				COALESCE(SUM(le.listened_ms), 0) as totalListenedMs,
				COALESCE(SUM(le.counted_play), 0) as totalPlays,
				COALESCE(SUM(le.completed), 0) as completedPlays,
				COALESCE(SUM(le.skipped), 0) as skippedPlays,
				COUNT(DISTINCT le.track_id) as uniqueTracks,
				COUNT(DISTINCT le.album_id) as uniqueAlbums,
				COUNT(DISTINCT LOWER(TRIM(COALESCE(le.artist, '')))) as uniqueArtists,
				COUNT(DISTINCT date(le.played_at)) as activeDays
			 FROM listening_events le
			 WHERE ${whereSql}`
		)
		.get(...baseParams) as {
		totalListenedMs: number;
		totalPlays: number;
		completedPlays: number;
		skippedPlays: number;
		uniqueTracks: number;
		uniqueAlbums: number;
		uniqueArtists: number;
		activeDays: number;
	};

	const streaks = computeStreaks(userId);
	const dailyAvgMs =
		overview.activeDays > 0 ? Math.round(overview.totalListenedMs / overview.activeDays) : 0;

	const totalDecided = overview.completedPlays + overview.skippedPlays;
	const completionRate =
		totalDecided > 0
			? Math.round((overview.completedPlays / totalDecided) * 100)
			: overview.totalPlays > 0
				? 100
				: 0;
	const skipRate = totalDecided > 0 ? Math.round((overview.skippedPlays / totalDecided) * 100) : 0;

	// 2. Top Songs (with optional song lookup search)
	const trimmedQuery = (songQuery || '').trim();
	const songFilterClause = trimmedQuery
		? `AND (LOWER(t.title) LIKE LOWER(?) OR LOWER(COALESCE(NULLIF(TRIM(t.artist), ''), a.artist, '')) LIKE LOWER(?) OR LOWER(COALESCE(a.title, '')) LIKE LOWER(?))`
		: '';
	const songParams = trimmedQuery
		? [...baseParams, `%${trimmedQuery}%`, `%${trimmedQuery}%`, `%${trimmedQuery}%`]
		: baseParams;

	const topSongs = db
		.prepare(
			`SELECT
				t.id as trackId,
				t.album_id as albumId,
				t.title as title,
				COALESCE(NULLIF(TRIM(t.artist), ''), a.artist, 'Unknown Artist') as artist,
				COALESCE(a.title, '') as albumTitle,
				a.cover_url as coverUrl,
				t.format as format,
				t.duration_ms as durationMs,
				SUM(le.listened_ms) as listenedMs,
				SUM(le.counted_play) as playCount,
				SUM(le.completed) as completedCount,
				SUM(le.skipped) as skipCount,
				MAX(le.played_at) as lastPlayedAt
			 FROM listening_events le
			 JOIN tracks t ON t.id = le.track_id
			 LEFT JOIN albums a ON a.id = t.album_id
			 WHERE ${whereSql} ${songFilterClause}
			 GROUP BY t.id
			 ORDER BY listenedMs DESC, playCount DESC
			 LIMIT ?`
		)
		.all(...songParams, songsLimit) as Array<{
		trackId: number;
		albumId: number;
		title: string;
		artist: string;
		albumTitle: string;
		coverUrl: string | null;
		format: string;
		durationMs: number | null;
		listenedMs: number;
		playCount: number;
		completedCount: number;
		skipCount: number;
		lastPlayedAt: string;
	}>;

	// 3. Top Artists
	const topArtists = db
		.prepare(
			`SELECT
				COALESCE(NULLIF(TRIM(le.artist), ''), 'Unknown Artist') as artist,
				SUM(le.listened_ms) as listenedMs,
				SUM(le.counted_play) as playCount,
				COUNT(DISTINCT le.track_id) as uniqueTracks,
				(SELECT am.image_url FROM artist_metadata am WHERE LOWER(am.name) = LOWER(COALESCE(NULLIF(TRIM(le.artist), ''), 'Unknown Artist')) LIMIT 1) as avatarUrl,
				(SELECT a2.cover_url FROM albums a2 WHERE LOWER(a2.artist) = LOWER(COALESCE(NULLIF(TRIM(le.artist), ''), 'Unknown Artist')) AND a2.cover_url IS NOT NULL LIMIT 1) as fallbackCoverUrl
			 FROM listening_events le
			 WHERE ${whereSql}
			 GROUP BY LOWER(COALESCE(NULLIF(TRIM(le.artist), ''), 'Unknown Artist'))
			 ORDER BY listenedMs DESC, playCount DESC
			 LIMIT ?`
		)
		.all(...baseParams, artistsLimit) as Array<{
		artist: string;
		listenedMs: number;
		playCount: number;
		uniqueTracks: number;
		avatarUrl: string | null;
		fallbackCoverUrl: string | null;
	}>;

	// 4. Top Albums
	const topAlbums = db
		.prepare(
			`SELECT
				a.id as albumId,
				a.title as title,
				a.artist as artist,
				a.cover_url as coverUrl,
				a.release_year as releaseYear,
				SUM(le.listened_ms) as listenedMs,
				SUM(le.counted_play) as playCount
			 FROM listening_events le
			 JOIN albums a ON a.id = le.album_id
			 WHERE ${whereSql}
			 GROUP BY a.id
			 ORDER BY listenedMs DESC, playCount DESC
			 LIMIT ?`
		)
		.all(...baseParams, albumsLimit) as Array<{
		albumId: number;
		title: string;
		artist: string;
		coverUrl: string | null;
		releaseYear: number | null;
		listenedMs: number;
		playCount: number;
	}>;

	// 5. Top Genres
	const topGenres = db
		.prepare(
			`SELECT
				COALESCE(NULLIF(TRIM(le.genre), ''), 'Untagged') as genre,
				SUM(le.listened_ms) as listenedMs,
				SUM(le.counted_play) as playCount
			 FROM listening_events le
			 WHERE ${whereSql}
			 GROUP BY LOWER(COALESCE(NULLIF(TRIM(le.genre), ''), 'Untagged'))
			 ORDER BY listenedMs DESC
			 LIMIT 10`
		)
		.all(...baseParams) as Array<{
		genre: string;
		listenedMs: number;
		playCount: number;
	}>;

	// 6. 24-Hour Listening Clock
	const hourlyRows = db
		.prepare(
			`SELECT
				CAST(strftime('%H', le.played_at) AS INTEGER) as hour,
				SUM(le.listened_ms) as listenedMs
			 FROM listening_events le
			 WHERE ${whereSql}
			 GROUP BY hour
			 ORDER BY hour ASC`
		)
		.all(...baseParams) as Array<{ hour: number; listenedMs: number }>;

	const hourly = Array.from({ length: 24 }, (_, h) => ({
		hour: h,
		listenedMs: hourlyRows.find((r) => r.hour === h)?.listenedMs || 0
	}));

	let peakHour = 0;
	let peakMs = 0;
	for (const b of hourly) {
		if (b.listenedMs > peakMs) {
			peakMs = b.listenedMs;
			peakHour = b.hour;
		}
	}
	const listenerPersona =
		peakMs === 0
			? 'Ready to Listen'
			: peakHour >= 22 || peakHour <= 4
				? 'Night Owl'
				: peakHour <= 10
					? 'Early Bird'
					: peakHour <= 16
						? 'Afternoon Groover'
						: 'Evening Audiophile';

	// 7. Daily Activity Trend (last 30 active/calendar buckets)
	const dailyTrend = db
		.prepare(
			`SELECT
				date(le.played_at) as day,
				SUM(le.listened_ms) as listenedMs,
				SUM(le.counted_play) as playCount
			 FROM listening_events le
			 WHERE ${whereSql}
			 GROUP BY day
			 ORDER BY day ASC
			 LIMIT 90`
		)
		.all(...baseParams) as Array<{ day: string; listenedMs: number; playCount: number }>;

	// 8. Audio Fidelity Breakdown (Hi-Res Lossless / CD Lossless / Lossy)
	const fidelityRows = db
		.prepare(
			`SELECT
				UPPER(COALESCE(le.format, 'FLAC')) as format,
				COALESCE(le.quality_rating, 'good') as qualityRating,
				SUM(le.listened_ms) as listenedMs
			 FROM listening_events le
			 WHERE ${whereSql}
			 GROUP BY UPPER(COALESCE(le.format, 'FLAC')), COALESCE(le.quality_rating, 'good')`
		)
		.all(...baseParams) as Array<{ format: string; qualityRating: string; listenedMs: number }>;

	const LOSSLESS_FORMATS = new Set(['FLAC', 'ALAC', 'WAV', 'AIFF', 'APE', 'WV', 'DSD', 'PCM']);
	let hiResMs = 0;
	let losslessMs = 0;
	let lossyMs = 0;
	for (const r of fidelityRows) {
		const isLossless = LOSSLESS_FORMATS.has(r.format);
		if (isLossless && r.qualityRating === 'perfect') {
			hiResMs += r.listenedMs;
		} else if (isLossless) {
			losslessMs += r.listenedMs;
		} else {
			lossyMs += r.listenedMs;
		}
	}

	// 9. Recently Played History (collapse consecutive identical-track flushes so historical rows stay clean)
	const rawRecentLimit = Math.min(recentLimit * 6, 1500);
	const rawRecentPlays = db
		.prepare(
			`SELECT
				le.id as eventId,
				t.id as trackId,
				t.album_id as albumId,
				t.title as title,
				COALESCE(NULLIF(TRIM(t.artist), ''), a.artist, 'Unknown Artist') as artist,
				COALESCE(a.title, '') as albumTitle,
				a.cover_url as coverUrl,
				le.listened_ms as listenedMs,
				le.counted_play as countedPlay,
				le.completed as completed,
				le.source as source,
				le.played_at as playedAt
			 FROM listening_events le
			 JOIN tracks t ON t.id = le.track_id
			 LEFT JOIN albums a ON a.id = t.album_id
			 WHERE ${whereSql}
			 ORDER BY le.played_at DESC, le.id DESC
			 LIMIT ?`
		)
		.all(...baseParams, rawRecentLimit) as Array<{
		eventId: number;
		trackId: number;
		albumId: number;
		title: string;
		artist: string;
		albumTitle: string;
		coverUrl: string | null;
		listenedMs: number;
		countedPlay: number;
		completed: number;
		source: string;
		playedAt: string;
	}>;

	const recentPlays: typeof rawRecentPlays = [];
	for (const ev of rawRecentPlays) {
		const prev = recentPlays[recentPlays.length - 1];
		if (prev && prev.trackId === ev.trackId) {
			prev.listenedMs += ev.listenedMs;
			prev.countedPlay = Math.max(prev.countedPlay, ev.countedPlay);
			prev.completed = Math.max(prev.completed, ev.completed);
			continue;
		}
		recentPlays.push({ ...ev });
		if (recentPlays.length >= recentLimit) break;
	}

	return {
		range,
		scope: userId === null ? 'all' : 'me',
		overview: {
			...overview,
			dailyAvgMs,
			currentStreakDays: streaks.currentStreakDays,
			longestStreakDays: streaks.longestStreakDays,
			completionRate,
			skipRate,
			listenerPersona,
			peakHour
		},
		fidelity: {
			hiResMs,
			losslessMs,
			lossyMs
		},
		topSongs,
		topArtists,
		topAlbums,
		topGenres,
		hourly,
		dailyTrend,
		recentPlays
	};
}

// =============================================================================
// Music Requests Feature Flag & CRUD
// =============================================================================

export type MusicRequestStatus = 'pending' | 'approved' | 'completed' | 'rejected';
export type MusicRequestType = 'song' | 'album';

export interface MusicRequest {
	id: number;
	user_id: number;
	username: string;
	request_type: MusicRequestType;
	title: string;
	artist: string;
	url: string | null;
	notes: string | null;
	status: MusicRequestStatus;
	admin_note: string | null;
	created_at: string;
	updated_at: string;
}

export function isRequestsDisabledByEnv(): boolean {
	const val = process.env.DISABLE_REQUESTS;
	return val === 'true' || val === '1';
}

export function isRequestsEnabled(): boolean {
	if (isRequestsDisabledByEnv()) return false;
	const row = db
		.prepare(`SELECT value FROM system_metadata WHERE key = 'requests_enabled'`)
		.get() as { value: string } | undefined;
	if (!row) return true; // Enabled by default unless disabled via env or settings
	return row.value !== 'false' && row.value !== '0';
}

export function setRequestsEnabled(enabled: boolean): void {
	db.prepare(
		`INSERT INTO system_metadata (key, value, updated_at)
		 VALUES ('requests_enabled', ?, datetime('now'))
		 ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = datetime('now')`
	).run(enabled ? 'true' : 'false');
}

export function getMusicRequests(statusFilter?: string): MusicRequest[] {
	if (statusFilter && statusFilter !== 'all') {
		return db
			.prepare(
				`SELECT * FROM music_requests
				 WHERE status = ?
				 ORDER BY CASE status WHEN 'pending' THEN 0 WHEN 'approved' THEN 1 WHEN 'completed' THEN 2 ELSE 3 END,
				          created_at DESC, id DESC`
			)
			.all(statusFilter) as MusicRequest[];
	}
	return db
		.prepare(
			`SELECT * FROM music_requests
			 ORDER BY CASE status WHEN 'pending' THEN 0 WHEN 'approved' THEN 1 WHEN 'completed' THEN 2 ELSE 3 END,
			          created_at DESC, id DESC`
		)
		.all() as MusicRequest[];
}

export function getPendingRequestsCount(): number {
	const row = db
		.prepare(`SELECT COUNT(*) as cnt FROM music_requests WHERE status = 'pending'`)
		.get() as { cnt: number } | undefined;
	return row?.cnt || 0;
}

export function getMusicRequestById(id: number): MusicRequest | null {
	return (
		(db.prepare(`SELECT * FROM music_requests WHERE id = ?`).get(id) as MusicRequest | undefined) ||
		null
	);
}

export function createMusicRequest(input: {
	userId: number;
	username: string;
	requestType: MusicRequestType;
	title: string;
	artist?: string;
	url?: string | null;
	notes?: string | null;
}): MusicRequest {
	const info = db
		.prepare(
			`INSERT INTO music_requests (user_id, username, request_type, title, artist, url, notes, status)
			 VALUES (?, ?, ?, ?, ?, ?, ?, 'pending')`
		)
		.run(
			input.userId,
			input.username,
			input.requestType === 'album' ? 'album' : 'song',
			input.title.trim(),
			(input.artist || '').trim(),
			input.url ? input.url.trim() : null,
			input.notes ? input.notes.trim() : null
		);
	return getMusicRequestById(Number(info.lastInsertRowid))!;
}

export function updateMusicRequest(
	id: number,
	patch: { status?: MusicRequestStatus; adminNote?: string | null }
): MusicRequest | null {
	const existing = getMusicRequestById(id);
	if (!existing) return null;
	const nextStatus = patch.status ?? existing.status;
	const nextAdminNote = patch.adminNote !== undefined ? patch.adminNote : existing.admin_note;
	db.prepare(
		`UPDATE music_requests
		 SET status = ?, admin_note = ?, updated_at = datetime('now')
		 WHERE id = ?`
	).run(nextStatus, nextAdminNote, id);
	return getMusicRequestById(id);
}

export function deleteMusicRequest(id: number): boolean {
	const info = db.prepare(`DELETE FROM music_requests WHERE id = ?`).run(id);
	return info.changes > 0;
}

// =============================================================================
// Custom Roles & Granular Permissions CRUD
// =============================================================================

export function getCustomRoles(): CustomRole[] {
	const rows = db
		.prepare(
			`SELECT id, name, description, permissions, system_key, created_at, updated_at
			 FROM custom_roles
			 ORDER BY
			   CASE system_key WHEN 'admin' THEN 0 WHEN 'user' THEN 1 ELSE 2 END ASC,
			   name COLLATE NOCASE ASC`
		)
		.all() as Array<{
		id: number;
		name: string;
		description: string;
		permissions: string;
		system_key: 'admin' | 'user' | null;
		created_at: string;
		updated_at: string;
	}>;
	return rows.map((r) => ({
		...r,
		permissions: parsePermissions(r.permissions)
	}));
}

export function getCustomRoleById(id: number): CustomRole | null {
	const row = db
		.prepare(`SELECT id, name, description, permissions, system_key, created_at, updated_at FROM custom_roles WHERE id = ?`)
		.get(id) as
		| {
				id: number;
				name: string;
				description: string;
				permissions: string;
				system_key: 'admin' | 'user' | null;
				created_at: string;
				updated_at: string;
		  }
		| undefined;
	if (!row) return null;
	return { ...row, permissions: parsePermissions(row.permissions) };
}

export function getRoleBySystemKey(systemKey: 'admin' | 'user'): CustomRole | null {
	const row = db
		.prepare(`SELECT id, name, description, permissions, system_key, created_at, updated_at FROM custom_roles WHERE system_key = ? LIMIT 1`)
		.get(systemKey) as
		| {
				id: number;
				name: string;
				description: string;
				permissions: string;
				system_key: 'admin' | 'user' | null;
				created_at: string;
				updated_at: string;
		  }
		| undefined;
	if (!row) return null;
	return { ...row, permissions: parsePermissions(row.permissions) };
}

export function createCustomRole(input: {
	name: string;
	description?: string;
	permissions: Partial<RolePermissions>;
}): { role?: CustomRole; error?: string } {
	const name = input.name.trim();
	if (!name || name.length < 2 || name.length > 40) {
		return { error: 'Role name must be 2–40 characters.' };
	}
	if (/^(admin|administrator|owner|user)$/i.test(name)) {
		return { error: 'That role name is reserved.' };
	}
	const perms = parsePermissions(input.permissions);
	try {
		const info = db
			.prepare(
				`INSERT INTO custom_roles (name, description, permissions) VALUES (?, ?, ?)`
			)
			.run(name, (input.description || '').trim(), JSON.stringify(perms));
		return { role: getCustomRoleById(Number(info.lastInsertRowid))! };
	} catch (err: any) {
		if (/UNIQUE/i.test(err?.message || '')) {
			return { error: 'A role with that name already exists.' };
		}
		return { error: err?.message || 'Failed to create role' };
	}
}

export function updateCustomRole(
	id: number,
	input: { name?: string; description?: string; permissions?: Partial<RolePermissions> },
	requestingIsOwner = false
): { role?: CustomRole; error?: string } {
	const existing = getCustomRoleById(id);
	if (!existing) return { error: 'Role not found' };

	if (existing.system_key === 'admin' && !requestingIsOwner) {
		return { error: 'Only the server Owner can edit the default Admin role.' };
	}

	const nextName = existing.system_key
		? existing.name
		: input.name !== undefined
			? input.name.trim()
			: existing.name;

	if (!existing.system_key) {
		if (!nextName || nextName.length < 2 || nextName.length > 40) {
			return { error: 'Role name must be 2–40 characters.' };
		}
		if (/^(admin|administrator|owner|user)$/i.test(nextName)) {
			return { error: 'That role name is reserved.' };
		}
	}
	const nextDesc = input.description !== undefined ? input.description.trim() : existing.description;
	const nextPerms = input.permissions !== undefined ? parsePermissions(input.permissions) : existing.permissions;

	try {
		db.prepare(
			`UPDATE custom_roles SET name = ?, description = ?, permissions = ?, updated_at = datetime('now') WHERE id = ?`
		).run(nextName, nextDesc, JSON.stringify(nextPerms), id);
		return { role: getCustomRoleById(id)! };
	} catch (err: any) {
		if (/UNIQUE/i.test(err?.message || '')) {
			return { error: 'A role with that name already exists.' };
		}
		return { error: err?.message || 'Failed to update role' };
	}
}

export function deleteCustomRole(id: number): { deleted: boolean; error?: string } {
	const existing = getCustomRoleById(id);
	if (!existing) return { deleted: false, error: 'Role not found' };
	if (existing.system_key) {
		return { deleted: false, error: 'Default roles (Admin and User) cannot be deleted.' };
	}
	const tx = db.transaction(() => {
		db.prepare(`UPDATE users SET custom_role_id = NULL WHERE custom_role_id = ?`).run(id);
		const info = db.prepare(`DELETE FROM custom_roles WHERE id = ?`).run(id);
		return info.changes > 0;
	});
	return { deleted: tx() };
}

/**
 * Returns all individual tracks stored inside internal "Singles" containers,
 * optionally filtered by search text or quality/format/issue flags.
 */
export function getSinglesTracks(search?: string, options?: SearchFilters): Track[] {
	const conditions: string[] = [`(a.is_singles_container = 1 OR LOWER(TRIM(a.title)) = 'singles')`];
	const params: any[] = [];

	if (search && search.trim()) {
		const term = `%${search.trim()}%`;
		conditions.push(`(t.title LIKE ? OR COALESCE(t.artist, a.artist) LIKE ? OR a.artist LIKE ?)`);
		params.push(term, term, term);
	}
	if (options?.filter === 'needs_attention') {
		conditions.push(`t.needs_attention = 1`);
	}
	if (options?.format) {
		conditions.push(`t.format = ?`);
		params.push(options.format);
	}
	if (options?.notFormat) {
		conditions.push(`t.format != ?`);
		params.push(options.notFormat);
	}
	if (options?.censorship) {
		conditions.push(`t.censorship = ?`);
		params.push(options.censorship);
	}
	if (options?.notCensorship) {
		conditions.push(`t.censorship != ?`);
		params.push(options.notCensorship);
	}
	if (options?.lyrics) {
		conditions.push(`t.lyrics = ?`);
		params.push(options.lyrics);
	}
	if (options?.notLyrics) {
		conditions.push(`t.lyrics != ?`);
		params.push(options.notLyrics);
	}
	if (options?.quality) {
		conditions.push(`t.quality_rating = ?`);
		params.push(options.quality);
	}
	if (options?.manuallyChecked !== undefined) {
		conditions.push(`t.manually_checked = ?`);
		params.push(options.manuallyChecked);
	}

	const whereClause = conditions.length > 0 ? `WHERE ${conditions.join(' AND ')}` : '';
	return db
		.prepare(
			`SELECT
				t.*,
				a.title as album_title,
				a.artist as album_artist,
				COALESCE(t.cover_url, a.cover_url) as album_cover_url,
				a.release_year as album_year
			 FROM tracks t
			 JOIN albums a ON a.id = t.album_id
			 ${whereClause}
			 ORDER BY COALESCE(t.artist, a.artist) COLLATE NOCASE ASC, t.title COLLATE NOCASE ASC`
		)
		.all(...params) as Track[];
}




