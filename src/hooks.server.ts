import { redirect, json, type RequestEvent } from '@sveltejs/kit';
import dns from 'node:dns';
import net from 'node:net';
import {
	isAuthDisabled,
	hasAnyUser,
	validateSession,
	getEffectivePermissions,
	SESSION_COOKIE_NAME
} from '$lib/server/auth.js';
import { EMPTY_PERMISSIONS, type RolePermissions } from '$lib/permissions.js';
import { getCustomRoleById } from '$lib/server/db.js';
import { backfillTrackBitrates, syncLibraryFromDisk, scanLibraryDirectory } from '$lib/server/scanner.js';

// Prioritize IPv4 over IPv6 in Node.js DNS resolution and disable Happy Eyeballs autoSelectFamily
// to prevent ETIMEDOUT when external APIs like coverartarchive.org, archive.org, or musicbrainz.org
// advertise IPv6 addresses unreachable on host or container network
try {
	if (typeof (net as any).setDefaultAutoSelectFamily === 'function') {
		(net as any).setDefaultAutoSelectFamily(false);
	}
	dns.setDefaultResultOrder('ipv4first');
} catch {
	// Ignore if unsupported in environment
}

if (!process.env.BODY_SIZE_LIMIT) {
	process.env.BODY_SIZE_LIMIT = 'Infinity';
}

// Library sync on startup is strictly opt-in (AUTO_SYNC_LIBRARY=true) to prevent automatically
// re-importing albums the user intentionally removed or has not yet tagged in the Scanner.
const shouldAutoSync = process.env.AUTO_SYNC_LIBRARY === 'true';
if (shouldAutoSync) {
	console.log('[Startup] AUTO_SYNC_LIBRARY=true: Initiating automated library sync from disk...');
	syncLibraryFromDisk()
		.then(() => backfillTrackBitrates())
		.catch((err) => console.warn('Startup library sync/backfill error:', err));
} else {
	backfillTrackBitrates().catch((err) => console.warn('Startup bitrate backfill error:', err));
}

// Warm up scanner cache in background so initial visit to /scan is instantaneous
setTimeout(() => {
	scanLibraryDirectory().catch((err) => console.warn('Startup library scanner warm-up error:', err));
}, 2000);

function isNonAdminAllowedApi(path: string, method: string): boolean {
	const m = method.toUpperCase();
	const isReadOnly = m === 'GET' || m === 'HEAD';

	// Auth endpoints (logout, status, change own password) + role preview exit/switch
	if (
		path === '/api/auth/logout' ||
		path === '/api/auth/status' ||
		path === '/api/auth/change-password' ||
		path === '/api/admin/roles/preview'
	) {
		return true;
	}

	// Mobile catalog, Live Sync, Playlists, User Listening Stats, Report Lyrics Issue, APK download
	if (
		(path === '/api/mobile/catalog' && isReadOnly) ||
		path === '/api/sync' ||
		path === '/api/sync/stream' ||
		path === '/api/playlists' ||
		path.startsWith('/api/playlists/') ||
		path === '/api/likes' ||
		(path === '/api/stats/listening' && m === 'POST') ||
		(path === '/api/stats/me' && isReadOnly) ||
		path === '/api/requests' ||
		(/^\/api\/requests\/\d+$/.test(path) && m === 'DELETE') ||
		(/^\/api\/tracks\/\d+\/report-lyrics$/.test(path) && m === 'POST') ||
		(path === '/api/apk' && isReadOnly)
	) {
		return true;
	}

	// Read-only audio streaming, lyrics, track metadata, covers, albums, artist info/avatars
	if (isReadOnly) {
		if (
			/^\/api\/tracks\/\d+(\/audio|\/lyrics)?$/.test(path) ||
			path === '/api/library/cover' ||
			/^\/api\/albums(\/\d+)?$/.test(path) ||
			(/^\/api\/artists\/[^/]+(\/avatar)?$/.test(path) &&
				!path.startsWith('/api/artists/enrich-all') &&
				!path.startsWith('/api/artists/refresh') &&
				!path.startsWith('/api/artists/search'))
		) {
			return true;
		}
	}

	return false;
}

function isAllowedApiForPermissions(path: string, method: string, perms: RolePermissions): boolean {
	if (isNonAdminAllowedApi(path, method)) return true;

	// Vault / Albums / Track edits
	if (path.startsWith('/api/albums') || path.startsWith('/api/musicbrainz')) {
		return perms.view_vault || perms.manage_fixer;
	}
	if (/^\/api\/tracks\/\d+\/lyrics$/.test(path)) {
		return perms.manage_lrc || perms.view_vault || perms.manage_fixer;
	}
	if (path.startsWith('/api/lyrics')) {
		return perms.manage_lrc || perms.view_vault;
	}
	if (path.startsWith('/api/tracks')) {
		return perms.view_vault || perms.manage_fixer || perms.manage_uploads;
	}
	// Fixer
	if (path.startsWith('/api/issues') || path.startsWith('/api/fixer-rules')) {
		return perms.manage_fixer;
	}
	// Scanner & Artist enrichment
	if (
		path.startsWith('/api/library/scan') ||
		path.startsWith('/api/library/import') ||
		path.startsWith('/api/library/merge') ||
		path.startsWith('/api/library/browse') ||
		path.startsWith('/api/artists/')
	) {
		return perms.manage_scan || perms.view_vault;
	}
	// Tagger
	if (path.startsWith('/api/tagger')) {
		return perms.manage_tagger;
	}
	// Uploads & yt-dlp
	if (
		path.startsWith('/api/ytdlp') ||
		path.startsWith('/api/library/quick-upload') ||
		path.startsWith('/api/library/folders') ||
		path.startsWith('/api/library/track/upload') ||
		path.startsWith('/api/library/cover/upload') ||
		path.startsWith('/api/library/cover/youtube')
	) {
		return perms.manage_uploads || perms.view_vault || perms.manage_tagger;
	}
	// Requests moderation
	if (path.startsWith('/api/requests')) {
		return perms.manage_requests;
	}
	// Users & Roles
	if (path.startsWith('/api/admin/users') || path.startsWith('/api/admin/roles')) {
		return perms.manage_users;
	}
	// System settings
	if (path.startsWith('/api/settings/')) {
		return perms.manage_system;
	}

	return false;
}

function isAllowedPageForPermissions(path: string, perms: RolePermissions): boolean {
	if (
		path === '/player' ||
		path.startsWith('/player/') ||
		path === '/stats' ||
		path.startsWith('/stats/') ||
		path === '/requests' ||
		path.startsWith('/requests/') ||
		path === '/settings' ||
		path.startsWith('/settings/')
	) {
		return true;
	}
	if (path === '/' || path.startsWith('/album/') || path === '/add' || path.startsWith('/add/')) {
		return perms.view_vault;
	}
	if (path === '/issues' || path.startsWith('/issues/')) {
		return perms.manage_fixer;
	}
	if (path === '/lrc-maker' || path.startsWith('/lrc-maker/')) {
		return perms.manage_lrc;
	}
	if (path === '/scan' || path.startsWith('/scan/')) {
		return perms.manage_scan;
	}
	if (path === '/tagger' || path.startsWith('/tagger/')) {
		return perms.manage_tagger;
	}
	return false;
}

export async function handle({
	event,
	resolve
}: {
	event: RequestEvent;
	resolve: (event: RequestEvent) => Promise<Response>;
}): Promise<Response> {
	const authDisabled = isAuthDisabled();
	event.locals.authDisabled = authDisabled;

	const path = event.url.pathname;

	// Allow static assets, favicon, and system files
	if (path.startsWith('/_app') || path.startsWith('/favicon') || path === '/robots.txt') {
		return resolve(event);
	}

	// Redirect legacy playlists paths into the unified Audiophile Studio Player
	if (path === '/playlists' || path === '/playlists/') {
		throw redirect(303, '/player?view=playlists');
	}
	const playlistMatch = path.match(/^\/playlist\/(\d+)\/?$/);
	if (playlistMatch) {
		throw redirect(303, `/player?playlistId=${playlistMatch[1]}`);
	}

	// Allow Subsonic REST API (authenticates via Subsonic protocol params u/t/s/p)
	if (path.startsWith('/rest')) {
		return resolve(event);
	}
	if (path.endsWith('.view') && !path.startsWith('/rest')) {
		throw redirect(307, `/rest${path}${event.url.search}`);
	}

	// Helper to apply active role preview cookie if the real user has manage_users permission
	function applyRolePreview(
		user: { id: number; is_owner?: number; role: string } | null,
		realPerms: RolePermissions,
		isAuthDisabledMode: boolean
	) {
		event.locals.realPermissions = realPerms;
		event.locals.permissions = realPerms;
		event.locals.previewRole = null;

		const previewCookie = event.cookies.get('vault_preview_role');
		if (!previewCookie || !user || !realPerms.manage_users) return;

		const roleId = parseInt(previewCookie, 10);
		if (isNaN(roleId)) {
			event.cookies.delete('vault_preview_role', { path: '/' });
			return;
		}
		const previewRole = getCustomRoleById(roleId);
		const realIsOwner = isAuthDisabledMode || user.is_owner === 1;
		if (!previewRole || (previewRole.system_key === 'admin' && !realIsOwner)) {
			event.cookies.delete('vault_preview_role', { path: '/' });
			return;
		}
		event.locals.previewRole = {
			id: previewRole.id,
			name: previewRole.name,
			system_key: previewRole.system_key ?? null
		};
		event.locals.permissions = { ...previewRole.permissions };
	}

	// If auth is globally disabled via environment variable
	if (authDisabled) {
		event.locals.user = { id: 1, username: 'admin', role: 'admin', is_owner: 1, custom_role_id: null };
		const realPerms = getEffectivePermissions(event.locals.user, true);
		applyRolePreview(event.locals.user, realPerms, true);

		if (path === '/login' || path === '/setup' || path === '/register') {
			throw redirect(303, event.locals.permissions.view_vault ? '/' : '/player');
		}
		if (event.locals.previewRole) {
			const perms = event.locals.permissions;
			if (path.startsWith('/api/')) {
				if (!isAllowedApiForPermissions(path, event.request.method, perms)) {
					return json({ error: 'Forbidden. Insufficient permissions.' }, { status: 403 });
				}
			} else if (!isAllowedPageForPermissions(path, perms)) {
				throw redirect(303, '/player');
			}
		}
		const response = await resolve(event);
		if (event.isDataRequest || path.endsWith('/__data.json')) {
			response.headers.set('Cache-Control', 'no-store, no-cache, must-revalidate');
		} else if (path === '/player' && response.status === 200) {
			response.headers.set('Cache-Control', 'no-cache');
		}
		return response;
	}

	// Check if any admin/user exists
	const usersExist = hasAnyUser();
	if (!usersExist) {
		// First-run: redirect to /setup if not already there
		if (path !== '/setup' && !path.startsWith('/api/auth/setup')) {
			if (path.startsWith('/api/')) {
				return json({ error: 'System uninitialized. Please visit /setup.' }, { status: 403 });
			}
			throw redirect(303, '/setup');
		}
		event.locals.user = null;
		event.locals.permissions = { ...EMPTY_PERMISSIONS };
		event.locals.previewRole = null;
		return resolve(event);
	}

	// Normal auth check with session cookie OR Authorization: Bearer <sessionId>
	const authHeader = event.request.headers.get('authorization');
	const bearerToken = authHeader?.startsWith('Bearer ') ? authHeader.slice(7).trim() : null;
	const sessionId = event.cookies.get(SESSION_COOKIE_NAME) || bearerToken;
	const user = sessionId ? validateSession(sessionId) : null;
	event.locals.user = user;
	const realPerms = getEffectivePermissions(user, false);
	applyRolePreview(user, realPerms, false);

	// If user is logged in
	if (user) {
		const bypassPermissions = !event.locals.previewRole && user.is_owner === 1;
		const perms = event.locals.permissions;

		if (path === '/login' || path === '/setup' || path === '/register') {
			throw redirect(303, perms.view_vault ? '/' : '/player');
		}

		// Granular permission check (enforced for all non-owner accounts and during role preview)
		if (!bypassPermissions) {
			if (path.startsWith('/api/')) {
				if (!isAllowedApiForPermissions(path, event.request.method, perms)) {
					return json({ error: 'Forbidden. Insufficient permissions.' }, { status: 403 });
				}
			} else {
				if (!isAllowedPageForPermissions(path, perms)) {
					throw redirect(303, '/player');
				}
			}
		}

		const response = await resolve(event);
		if (event.isDataRequest || path.endsWith('/__data.json')) {
			response.headers.set('Cache-Control', 'no-store, no-cache, must-revalidate');
		} else if (path === '/player' && response.status === 200) {
			response.headers.set('Cache-Control', 'no-cache');
		}
		return response;
	}

	// If user is NOT logged in
	const isAuthRoute =
		path === '/login' ||
		path === '/register' ||
		path.startsWith('/api/auth/login') ||
		path.startsWith('/api/auth/register') ||
		path.startsWith('/api/auth/logout') ||
		path.startsWith('/api/auth/status');

	if (!isAuthRoute) {
		if (path.startsWith('/api/')) {
			return json({ error: 'Unauthorized. Please log in.' }, { status: 401 });
		}
		throw redirect(303, `/login?redirect=${encodeURIComponent(path)}`);
	}

	return resolve(event);
}
