<script lang="ts">
	import './layout.css';
	import { onMount } from 'svelte';
	import { page } from '$app/state';
	import Navbar from '$lib/components/Navbar.svelte';
	import GlobalMiniPlayer from '$lib/components/GlobalMiniPlayer.svelte';
	import SyncRoomModal from '$lib/components/SyncRoomModal.svelte';
	import ConfirmModal from '$lib/components/ConfirmModal.svelte';
	import { player } from '$lib/services/player.svelte.js';
	import { theme } from '$lib/services/theme.svelte.js';
	import { APP_VERSION } from '$lib/version.js';
	import { Eye, LogOut } from '@lucide/svelte';
	import type { LayoutData } from './$types.js';

	let { data, children }: { data: LayoutData; children: any } = $props();
	let exitingPreview = $state(false);

	async function exitRolePreview() {
		if (exitingPreview) return;
		exitingPreview = true;
		try {
			await fetch('/api/admin/roles/preview', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ roleId: null })
			});
			window.location.href = '/settings';
		} catch {
			exitingPreview = false;
		}
	}

	const currentPath = $derived(page.url.pathname);
	const isAuthPage = $derived(currentPath === '/login' || currentPath === '/setup' || currentPath === '/register');
	const isPlayerPage = $derived(currentPath.startsWith('/player'));
	const isTaggerPage = $derived(currentPath.startsWith('/tagger'));
	const isFullViewportPage = $derived(isPlayerPage || isTaggerPage);
	const isLrcMakerPage = $derived(currentPath.startsWith('/lrc-maker'));

	let audioElement = $state<HTMLAudioElement | null>(null);

	onMount(() => {
		theme.init();
		if (audioElement) {
			player.init(audioElement);
		}
	});

	function handleGlobalKeyDown(e: KeyboardEvent) {
		// /player has its own keyboard shortcuts, /lrc-maker uses Space for lyrics syncing, and auth pages have no player
		if (isPlayerPage || isLrcMakerPage || isAuthPage) return;

		// Only intercept Space when the mini-player is actually visible on screen
		if (!player.currentTrack) return;

		const target = e.target as HTMLElement | null;
		const isRangeSlider = target?.tagName === 'INPUT' && (target as HTMLInputElement).type === 'range';

		if (
			!isRangeSlider &&
			target &&
			(target.tagName === 'INPUT' ||
				target.tagName === 'TEXTAREA' ||
				target.tagName === 'SELECT' ||
				target.isContentEditable ||
				target.getAttribute('role') === 'textbox' ||
				target.closest('dialog, [role="dialog"]'))
		) {
			return;
		}

		if (e.code === 'Space' || e.key === ' ') {
			e.preventDefault();
			e.stopPropagation();
			player.togglePlay();
		}
	}
</script>

<svelte:window onkeydown={handleGlobalKeyDown} />

<svelte:head>
	<title>Trax Vault - Music Quality & Lyrics Tracker</title>
	<meta name="description" content="Self-hosted music quality, censorship, and lyrics tracker" />
	{#if isFullViewportPage}
		<style>
			html,
			body {
				position: fixed !important;
				width: 100% !important;
				height: 100% !important;
				height: 100svh !important;
				overflow: hidden !important;
				overscroll-behavior: none !important;
				-webkit-overflow-scrolling: touch !important;
			}
		</style>
	{/if}
</svelte:head>

<!-- Persistent Global HTML5 Audio Element -->
<audio bind:this={audioElement} preload="metadata" class="hidden"></audio>

<div class="bg-neutral-950 text-neutral-100 flex flex-col font-sans selection:bg-emerald-600 selection:text-white {isFullViewportPage ? 'fixed inset-0 h-[100svh] overflow-hidden' : 'min-h-screen'}">
	{#if !isAuthPage && data.previewRole}
		<div class="shrink-0 z-50 bg-amber-500/15 border-b border-amber-500/40 backdrop-blur-md px-3 py-1.5 text-xs text-amber-200 flex items-center justify-between gap-3">
			<div class="flex items-center gap-2 min-w-0">
				<Eye class="w-3.5 h-3.5 text-amber-400 shrink-0" />
				<span class="truncate">
					Previewing role: <strong class="text-amber-100">{data.previewRole.name}</strong>
				</span>
			</div>
			<button
				type="button"
				onclick={exitRolePreview}
				disabled={exitingPreview}
				class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md bg-amber-500 hover:bg-amber-400 text-neutral-950 font-bold text-[11px] transition shrink-0 cursor-pointer disabled:opacity-60"
			>
				<LogOut class="w-3 h-3" />
				<span>{exitingPreview ? 'Exiting...' : 'Exit Role'}</span>
			</button>
		</div>
	{/if}

	{#if !isAuthPage}
		<Navbar
			issuesCount={data.stats?.total_needs_attention || 0}
			requestsEnabled={data.requestsEnabled ?? true}
			pendingRequestsCount={data.pendingRequestsCount || 0}
			user={data.user}
			authDisabled={data.authDisabled}
			permissions={data.permissions}
		/>
	{/if}

	<main class="flex-1 min-h-0 {isFullViewportPage ? 'overflow-hidden flex flex-col' : player.currentTrack ? 'pb-28' : 'pb-16'}">
		{@render children()}
	</main>

	<!-- Global Floating Mini Player on non-player tabs -->
	{#if !isAuthPage && !isPlayerPage && player.currentTrack}
		<GlobalMiniPlayer />
	{/if}

	{#if !isAuthPage && !isFullViewportPage}
		<footer class="border-t border-neutral-900 bg-neutral-950 py-6 text-center text-xs text-neutral-500 {player.currentTrack ? 'mb-16' : ''}">
			<div class="mx-auto max-w-7xl px-4 flex flex-col sm:flex-row items-center justify-between gap-3">
				<p>
					<span class="font-bold text-neutral-400">Trax Vault v{APP_VERSION}</span> • Self-hosted with SQLite & MusicBrainz
				</p>
				<p class="text-[11px] text-neutral-600">
					Track FLAC/MP3 formats, bad quality encodes, lyrics (.lrc/plain), and censored tracks.
				</p>
			</div>
		</footer>
	{/if}

	<!-- Global Multi-Device Sync & Listen Together Modal -->
	{#if !isAuthPage}
		<SyncRoomModal />
	{/if}

	<!-- Global Confirmation & Alert Modal -->
	<ConfirmModal />
</div>
