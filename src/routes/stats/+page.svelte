<script lang="ts">
	import { goto } from '$app/navigation';
	import type { PageData } from './$types.js';
	import UserStatsPanel from '$lib/components/UserStatsPanel.svelte';

	let { data }: { data: PageData } = $props();
	const isAdmin = $derived(Boolean(data.authDisabled || data.user?.role === 'admin'));

	function handlePlayTrack(trackId: number, albumId: number) {
		goto(`/player?albumId=${albumId}&trackId=${trackId}`);
	}

	function handleOpenAlbum(albumId: number) {
		goto(`/player?albumId=${albumId}`);
	}

	function handleOpenArtist(artistName: string) {
		goto(`/player?artist=${encodeURIComponent(artistName)}`);
	}
</script>

<svelte:head>
	<title>Listening Statistics &mdash; Trax Vault</title>
</svelte:head>

<div class="mx-auto max-w-6xl px-3 sm:px-6 py-4 sm:py-6">
	<div class="rounded-2xl border border-neutral-800/80 bg-neutral-900/50 backdrop-blur-xl overflow-hidden shadow-2xl">
		<UserStatsPanel
			{isAdmin}
			onPlayTrackId={handlePlayTrack}
			onOpenAlbumId={handleOpenAlbum}
			onOpenArtistName={handleOpenArtist}
		/>
	</div>
</div>
