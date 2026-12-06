/// <reference types="@sveltejs/kit" />
import { immutable, assets, prerendered } from '$app/manifest';
import { version } from '$app/env';

const CACHE_NAME = `traxvault-cache-${version}`;

// Assets to pre-cache on service worker install
const ASSETS = [
	...immutable,
	...assets,
	...prerendered
];
const ASSET_SET = new Set(ASSETS);

const PRECACHE_ROUTES = ['/player', '/'];

self.addEventListener('install', (event: any) => {
	event.waitUntil(
		caches
			.open(CACHE_NAME)
			.then(async (cache) => {
				await cache.addAll(ASSETS);
				// Pre-cache application shell routes for offline fallback
				for (const route of PRECACHE_ROUTES) {
					try {
						const res = await fetch(route, { cache: 'no-store' });
						if (res && res.status === 200) {
							await cache.put(route, res);
						}
					} catch {}
				}
			})
			.then(() => (self as any).skipWaiting())
	);
});

self.addEventListener('activate', (event: any) => {
	event.waitUntil(
		caches.keys().then(async (keys) => {
			for (const key of keys) {
				if (key !== CACHE_NAME) {
					await caches.delete(key);
				}
			}
			await (self as any).clients.claim();
		})
	);
});

self.addEventListener('fetch', (event: any) => {
	const url = new URL(event.request.url);

	// Only handle same-origin GET requests
	if (event.request.method !== 'GET') return;
	if (url.origin !== self.location.origin) return;

	// Bypass caching for audio streams, Subsonic REST, and SSE streams
	if (url.pathname.includes('/api/tracks/') && url.pathname.includes('/audio')) return;
	if (url.pathname.startsWith('/rest/')) return;
	if (url.pathname.startsWith('/api/sync/stream') || url.pathname.startsWith('/api/sync/events')) return;

	const isImmutableAsset = url.pathname.includes('/_app/immutable/');
	const isStaticAsset = ASSET_SET.has(url.pathname);

	event.respondWith(
		(async () => {
			const cache = await caches.open(CACHE_NAME);

			// 1. Cache-first ONLY for immutable build chunks and static assets (JS/CSS/icons)
			if (isImmutableAsset || isStaticAsset) {
				const cachedAsset = await cache.match(event.request);
				if (cachedAsset) {
					return cachedAsset;
				}
			}

			// 2. Network-first for ALL dynamic routes, /__data.json, and /api/ endpoints
			// Ensures newly added songs, playlists, and updated covers ALWAYS show immediately!
			try {
				const isDynamicData = url.pathname.endsWith('/__data.json') || event.request.mode === 'navigate';
				const response = isDynamicData
					? await fetch(event.request, { cache: 'no-store' })
					: await fetch(event.request);
				if (response.status === 200) {
					if (event.request.mode === 'navigate' || url.pathname === '/player' || url.pathname === '/') {
						cache.put('/player', response.clone());
						cache.put(event.request, response.clone());
					} else if (url.pathname.endsWith('/__data.json')) {
						cache.put(event.request, response.clone());
						if (url.pathname.includes('/player')) {
							cache.put('/player/__data.json', response.clone());
						}
					} else if (isImmutableAsset || isStaticAsset) {
						cache.put(event.request, response.clone());
					}
				}
				return response;
			} catch (err) {
				// 3. Offline fallback for SvelteKit data requests
				if (url.pathname.endsWith('/__data.json')) {
					const cachedData =
						(await cache.match(event.request, { ignoreSearch: true })) ||
						(await cache.match('/player/__data.json', { ignoreSearch: true }));
					if (cachedData) {
						return cachedData;
					}
					return new Response(
						JSON.stringify({
							type: 'data',
							nodes: [
								null,
								{
									type: 'data',
									data: {
										albums: [],
										playlists: [],
										artists: [],
										initialAlbumId: null,
										initialTrackId: null,
										initialPlaylistId: null,
										initialArtist: null,
										initialView: 'albums'
									}
								}
							]
						}),
						{
							status: 200,
							headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' }
						}
					);
				}

				// 4. Offline fallback for document navigation
				if (event.request.mode === 'navigate' || url.pathname.startsWith('/player') || url.pathname === '/') {
					const offlinePlayer =
						(await cache.match(event.request, { ignoreSearch: true })) ||
						(await cache.match('/player', { ignoreSearch: true })) ||
						(await cache.match('/', { ignoreSearch: true }));
					if (offlinePlayer) {
						return offlinePlayer;
					}
				}

				// 5. Fallback for any other cached asset
				const fallback = await cache.match(event.request);
				if (fallback) return fallback;

				throw err;
			}
		})()
	);
});
