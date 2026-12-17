<script lang="ts">
	import { onMount } from 'svelte';
	import type { PageData } from './$types.js';
	import type { Track, Album } from '$lib/types/index.js';
	import AlbumCard from '$lib/components/AlbumCard.svelte';
	import {
		formatDuration,
		FORMAT_OPTIONS,
		QUALITY_OPTIONS,
		CENSORSHIP_OPTIONS,
		LYRICS_OPTIONS,
		getFormatBadgeClass
	} from '$lib/utils.js';
	import {
		Disc,
		Disc3,
		Plus,
		Search,
		TriangleAlert,
		AlertTriangle,
		CheckCircle2,
		ShieldAlert,
		FileText,
		Sparkles,
		Flame,
		Layers,
		ArrowRight,
		SlidersHorizontal,
		RotateCcw,
		Music,
		Grid,
		ListMusic,
		Filter,
		Trash2,
		Upload,
		ChevronDown,
		ChevronRight,
		User
	} from '@lucide/svelte';
	import CustomCheckbox from '$lib/components/CustomCheckbox.svelte';
	import CustomSelect from '$lib/components/CustomSelect.svelte';
	import MergeAlbumsModal from '$lib/components/MergeAlbumsModal.svelte';
	import QuickUploadModal from '$lib/components/QuickUploadModal.svelte';
	import { goto, invalidateAll } from '$app/navigation';
	import { player } from '$lib/services/player.svelte.js';
	import { confirmAction, alertAction } from '$lib/services/dialog.svelte.js';

	let { data }: { data: PageData } = $props();

	let collapsedSingleArtists = $state<Record<string, boolean>>({});

	const groupedSingles = $derived.by(() => {
		const map = new Map<string, { artist: string; albumId: number; tracks: Track[] }>();
		for (const single of data.singlesTracks || []) {
			const artistName = (single.album_artist || single.artist || 'Unknown Artist').trim();
			const key = artistName.toLowerCase();
			let group = map.get(key);
			if (!group) {
				group = { artist: artistName, albumId: single.album_id, tracks: [] };
				map.set(key, group);
			}
			group.tracks.push(single);
		}
		return Array.from(map.values()).sort((a, b) => a.artist.localeCompare(b.artist));
	});

	function toggleSingleArtistGroup(artist: string) {
		const key = artist.toLowerCase();
		collapsedSingleArtists = {
			...collapsedSingleArtists,
			[key]: !collapsedSingleArtists[key]
		};
	}

	let searchQuery = $state(data.searchQuery);
	let selectedFormat = $state(data.activeFormat || 'all');
	let selectedCensorship = $state(data.activeCensorship || 'all');
	let selectedLyrics = $state(data.activeLyrics || 'all');
	let currentView = $state<'albums' | 'singles' | 'tracks'>(data.activeView || 'albums');
	let showUploadModal = $state(false);

	let selectedAlbumIds = $state<number[]>([]);
	let isBatchDeleting = $state(false);
	let isBatchMerging = $state(false);
	let showBatchMergeModal = $state(false);
	let mergeModalPrimaryAlbum = $state<Album | null>(null);
	let mergeModalSecondaryAlbum = $state<Album | null>(null);

	const activeFilterCount = $derived(
		(selectedFormat !== 'all' && selectedFormat !== '' ? 1 : 0) +
		(selectedCensorship !== 'all' && selectedCensorship !== '' ? 1 : 0) +
		(selectedLyrics !== 'all' && selectedLyrics !== '' ? 1 : 0)
	);

	let tracksList = $state<Track[]>([...data.matchingTracks]);

	$effect(() => {
		searchQuery = data.searchQuery;
		selectedFormat = data.activeFormat || 'all';
		selectedCensorship = data.activeCensorship || 'all';
		selectedLyrics = data.activeLyrics || 'all';
		currentView = data.activeView || 'albums';
		tracksList = [...data.matchingTracks];
	});

	onMount(() => {
		// Put mobile users on the player page by default
		if (typeof window !== 'undefined' && window.innerWidth < 768) {
			goto('/player', { replaceState: true });
			return;
		}
		// Restore persisted Vault filters when returning from an album
		try {
			if (typeof window !== 'undefined' && !window.location.search) {
				const saved = sessionStorage.getItem('traxvault_vault_filters');
				if (saved && saved.length > 0) {
					goto(`/?${saved}`, { replaceState: true });
				}
			} else if (typeof window !== 'undefined' && window.location.search) {
				sessionStorage.setItem('traxvault_vault_filters', window.location.search.replace(/^\?/, ''));
			}
		} catch {}
	});

	function toggleAlbumSelect(id: number) {
		if (selectedAlbumIds.includes(id)) {
			selectedAlbumIds = selectedAlbumIds.filter((x) => x !== id);
		} else {
			selectedAlbumIds = [...selectedAlbumIds, id];
		}
	}

	function toggleSelectAll() {
		if (selectedAlbumIds.length === data.albums.length) {
			selectedAlbumIds = [];
		} else {
			selectedAlbumIds = data.albums.map((a) => a.id);
		}
	}

	async function handleBatchDelete() {
		if (selectedAlbumIds.length === 0) return;
		const count = selectedAlbumIds.length;
		const confirmed = await confirmAction({
			title: 'Unvault Selected Albums',
			message: `Remove ${count} selected ${count === 1 ? 'album' : 'albums'} from Vault?\n\nAudio files on disk in your music directory will NOT be deleted, and the albums will return to the Library Scanner.`,
			confirmText: `Unvault ${count} ${count === 1 ? 'Album' : 'Albums'}`,
			danger: true
		});
		if (!confirmed) return;

		isBatchDeleting = true;
		try {
			const res = await fetch('/api/albums', {
				method: 'DELETE',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ ids: selectedAlbumIds })
			});

			if (res.ok) {
				selectedAlbumIds = [];
				await invalidateAll();
			} else {
				const errData = await res.json().catch(() => ({}));
				await alertAction(`Failed to remove albums: ${errData.error || res.statusText}`, 'Error');
			}
		} catch (err: any) {
			console.error('Failed to batch remove albums:', err);
			await alertAction(`Failed to remove albums: ${err.message}`, 'Error');
		} finally {
			isBatchDeleting = false;
		}
	}

	function handleBatchMerge() {
		if (selectedAlbumIds.length < 2) return;
		const targetId = selectedAlbumIds[0];
		const srcId = selectedAlbumIds[1];
		mergeModalPrimaryAlbum = data.albums.find((a) => a.id === targetId) || null;
		mergeModalSecondaryAlbum = data.albums.find((a) => a.id === srcId) || null;
		showBatchMergeModal = true;
	}

	function applyFilters(overrides: {
		q?: string;
		filter?: string;
		format?: string;
		censor?: string;
		lyrics?: string;
		view?: 'albums' | 'singles' | 'tracks';
	} = {}) {
		selectedAlbumIds = [];
		const params = new URLSearchParams(window.location.search);

		const q = overrides.q !== undefined ? overrides.q : searchQuery;
		if (q.trim()) params.set('q', q.trim());
		else params.delete('q');

		const f = overrides.filter !== undefined ? overrides.filter : data.activeFilter;
		if (f && f !== 'all') params.set('filter', f);
		else params.delete('filter');

		const fmt = overrides.format !== undefined ? overrides.format : selectedFormat;
		if (fmt && fmt !== 'all') params.set('format', fmt);
		else params.delete('format');

		const cens = overrides.censor !== undefined ? overrides.censor : selectedCensorship;
		if (cens && cens !== 'all') params.set('censor', cens);
		else params.delete('censor');

		const lyr = overrides.lyrics !== undefined ? overrides.lyrics : selectedLyrics;
		if (lyr && lyr !== 'all') params.set('lyrics', lyr);
		else params.delete('lyrics');

		const v = overrides.view !== undefined ? overrides.view : currentView;
		if (v && v !== 'albums') params.set('view', v);
		else params.delete('view');

		const qs = params.toString();
		try {
			if (qs) sessionStorage.setItem('traxvault_vault_filters', qs);
			else sessionStorage.removeItem('traxvault_vault_filters');
		} catch {}

		goto(qs ? `/?${qs}` : '/');
	}

	function handleSearchSubmit(e: Event) {
		e.preventDefault();
		applyFilters({ q: searchQuery });
	}

	function setFilterPill(filterVal: string) {
		applyFilters({ filter: filterVal });
	}

	function resetAll() {
		searchQuery = '';
		selectedFormat = 'all';
		selectedCensorship = 'all';
		selectedLyrics = 'all';
		try {
			sessionStorage.removeItem('traxvault_vault_filters');
		} catch {}
		goto('/');
	}

	async function quickFixTrack(trackId: number, patch: Partial<Track>) {
		try {
			const res = await fetch(`/api/tracks/${trackId}`, {
				method: 'PATCH',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify(patch)
			});
			if (res.ok) {
				const json = await res.json();
				if (json.track) {
					const idx = tracksList.findIndex((t) => t.id === trackId);
					if (idx !== -1) tracksList[idx] = json.track;
				}
				await invalidateAll();
			}
		} catch (err) {
			console.error('Failed to quick fix track:', err);
		}
	}

	async function removeTrackFromVault(trackId: number, title: string) {
		const confirmed = await confirmAction({
			title: 'Remove Song from Vault',
			message: `Remove song "${title}" from Vault?\n\nAudio file on disk will NOT be deleted, and can be re-scanned at any time.`,
			confirmText: 'Remove Song',
			danger: true
		});
		if (!confirmed) return;

		try {
			const res = await fetch(`/api/tracks/${trackId}`, { method: 'DELETE' });
			if (res.ok) {
				tracksList = tracksList.filter((t) => t.id !== trackId);
				await invalidateAll();
			} else {
				const errData = await res.json().catch(() => ({}));
				await alertAction(`Failed to remove track: ${errData.error || res.statusText}`, 'Error');
			}
		} catch (err: any) {
			console.error('Failed to delete track:', err);
			await alertAction(`Failed to remove track: ${err.message}`, 'Error');
		}
	}
</script>

<div class="mx-auto max-w-7xl px-4 py-5 sm:px-6">
	<!-- Search, Actions & Always-Visible Unified Filters -->
	<section class="mb-5 space-y-3 rounded-2xl border border-neutral-800 bg-neutral-900/40 p-3.5 sm:p-4 shadow-md">
		<!-- Top Row: Search + View Switcher + Add Album / yt-dlp -->
		<div class="flex flex-col md:flex-row items-stretch md:items-center gap-2.5">
			<form onsubmit={handleSearchSubmit} class="relative flex-1">
				<Search class="absolute left-3 top-1/2 -translate-y-1/2 h-4 w-4 text-neutral-500" />
				<input
					type="text"
					bind:value={searchQuery}
					placeholder="Search artists, albums, or tags (!flac, censored...)"
					class="w-full rounded-xl border border-neutral-700 bg-neutral-950 pl-9 pr-20 py-2 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
				/>
				<div class="absolute right-1.5 top-1/2 -translate-y-1/2 flex items-center gap-1">
					{#if searchQuery}
						<button
							type="button"
							onclick={() => { searchQuery = ''; applyFilters({ q: '' }); }}
							class="rounded-lg p-1 text-neutral-500 hover:text-white cursor-pointer"
						>
							<RotateCcw class="h-3 w-3" />
						</button>
					{/if}
					<button
						type="submit"
						class="rounded-lg bg-emerald-600 px-2.5 py-1 text-xs font-semibold text-white hover:bg-emerald-500 transition cursor-pointer"
					>
						Search
					</button>
				</div>
			</form>

			<div class="flex flex-wrap items-center gap-2">
				<!-- View Mode Toggle: Albums vs Song Files -->
				<div class="flex items-center rounded-xl border border-neutral-800 bg-neutral-950 p-0.5">
					<button
						type="button"
						onclick={() => applyFilters({ view: 'albums' })}
						class="flex items-center gap-1 rounded-lg px-2.5 py-1.5 text-xs font-semibold transition cursor-pointer {currentView === 'albums' ? 'bg-emerald-600 text-white' : 'text-neutral-400 hover:text-white'}"
					>
						<Grid class="h-3.5 w-3.5" />
						<span>Albums ({data.albums.length})</span>
					</button>
					<button
						type="button"
						onclick={() => applyFilters({ view: 'singles' })}
						class="flex items-center gap-1 rounded-lg px-2.5 py-1.5 text-xs font-semibold transition cursor-pointer {currentView === 'singles' ? 'bg-emerald-600 text-white' : 'text-neutral-400 hover:text-white'}"
					>
						<Music class="h-3.5 w-3.5" />
						<span>Singles ({data.singlesTracks?.length || 0})</span>
					</button>
					<button
						type="button"
						onclick={() => applyFilters({ view: 'tracks' })}
						class="flex items-center gap-1 rounded-lg px-2.5 py-1.5 text-xs font-semibold transition cursor-pointer {currentView === 'tracks' ? 'bg-emerald-600 text-white' : 'text-neutral-400 hover:text-white'}"
					>
						<ListMusic class="h-3.5 w-3.5" />
						<span>Songs ({data.totalMatchingTracks})</span>
					</button>
				</div>

				<button
					type="button"
					onclick={() => (showUploadModal = true)}
					class="flex items-center gap-1.5 rounded-xl bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 px-3 py-1.5 text-xs font-semibold text-neutral-200 transition cursor-pointer shrink-0"
					title="Upload songs directly to music library"
				>
					<Upload class="h-3.5 w-3.5 text-emerald-400" />
					<span>Upload</span>
				</button>

				<a
					href="/add"
					class="flex items-center gap-1.5 rounded-xl bg-emerald-600 px-3 py-1.5 text-xs font-semibold text-white shadow-md shadow-emerald-600/20 transition hover:bg-emerald-500 active:scale-95 shrink-0"
				>
					<Plus class="h-4 w-4" />
					<span>Add Album</span>
				</a>
			</div>
		</div>

		<!-- Unified Always-Visible Filters Row -->
		<div class="flex flex-wrap items-center gap-2 pt-2.5 border-t border-neutral-800/60 text-xs">
			<button
				type="button"
				onclick={() => setFilterPill('all')}
				class="rounded-lg px-2.5 py-1.5 text-xs font-semibold transition cursor-pointer {data.activeFilter === 'all' ? 'bg-emerald-600 text-white' : 'bg-neutral-950 border border-neutral-800 text-neutral-400 hover:bg-neutral-800 hover:text-neutral-200'}"
			>
				All Albums
			</button>

			<button
				type="button"
				onclick={() => setFilterPill('needs_attention')}
				class="flex items-center gap-1.5 rounded-lg px-2.5 py-1.5 text-xs font-semibold transition cursor-pointer {data.activeFilter === 'needs_attention' ? 'bg-amber-600 text-white' : 'bg-neutral-950 border border-neutral-800 text-neutral-400 hover:bg-neutral-800 hover:text-neutral-200'}"
			>
				<TriangleAlert class="h-3 w-3" />
				Needs Fix ({data.stats.total_needs_attention})
			</button>

			<div class="h-4 w-px bg-neutral-800 mx-0.5 hidden sm:block"></div>

			<CustomSelect
				value={selectedFormat}
				onchange={(val) => applyFilters({ format: String(val) })}
				class={selectedFormat !== 'all' && selectedFormat !== '' ? '!border-emerald-500 !text-emerald-300' : ''}
				options={[
					{ value: 'all', label: 'All Formats' },
					{ value: '!FLAC', label: '!FLAC (Non-FLAC)' },
					{ value: 'FLAC', label: 'FLAC' },
					{ value: 'MP3', label: 'MP3' },
					{ value: 'MP3_320', label: 'MP3 320k' },
					{ value: 'MP3_V0', label: 'MP3 V0' },
					{ value: 'MP3_128', label: 'MP3 128k' },
					{ value: 'AAC_256', label: 'AAC' },
					{ value: 'WAV', label: 'WAV' }
				]}
			/>

			<CustomSelect
				value={selectedCensorship}
				onchange={(val) => applyFilters({ censor: String(val) })}
				class={selectedCensorship !== 'all' && selectedCensorship !== '' ? '!border-emerald-500 !text-emerald-300' : ''}
				options={[
					{ value: 'all', label: 'All Censorship' },
					{ value: 'censored', label: 'Censored' },
					{ value: 'explicit', label: 'Explicit' },
					{ value: 'clean_original', label: 'Clean' },
					{ value: '!censored', label: '!Censored' }
				]}
			/>

			<CustomSelect
				value={selectedLyrics}
				onchange={(val) => applyFilters({ lyrics: String(val) })}
				class={selectedLyrics !== 'all' && selectedLyrics !== '' ? '!border-emerald-500 !text-emerald-300' : ''}
				options={[
					{ value: 'all', label: 'All Lyrics' },
					{ value: 'missing', label: 'No Lyrics' },
					{ value: 'censored_lrc', label: 'Censored LRC' },
					{ value: 'unsynced_lrc', label: 'Unsynced LRC' },
					{ value: 'synced_lrc', label: 'Synced LRC' },
					{ value: 'plain_txt', label: 'Plain TXT' },
					{ value: '!missing', label: 'Has Lyrics' }
				]}
			/>

			{#if activeFilterCount > 0 || searchQuery || data.activeFilter !== 'all'}
				<button
					type="button"
					onclick={resetAll}
					class="text-neutral-400 hover:text-rose-400 text-xs underline ml-auto cursor-pointer"
				>
					Reset
				</button>
			{/if}
		</div>
	</section>

	<!-- VIEW 1: ALBUMS GRID -->
	{#if currentView === 'albums'}
		{#if data.albums.length > 0}
			<!-- Multi-select Toolbar Header -->
			<div class="mb-3.5 flex flex-wrap items-center justify-between gap-2.5 rounded-xl border border-neutral-800/80 bg-neutral-900/40 px-3.5 py-2.5 backdrop-blur-sm">
				<div class="flex items-center gap-2.5">
					<button
						type="button"
						onclick={toggleSelectAll}
						class="flex items-center gap-2 rounded-lg border border-neutral-700/80 bg-neutral-950/80 px-2.5 py-1 text-xs font-semibold text-neutral-300 hover:border-neutral-600 hover:text-white transition cursor-pointer"
					>
						<CustomCheckbox
							checked={selectedAlbumIds.length > 0 && selectedAlbumIds.length === data.albums.length}
							onchange={toggleSelectAll}
						/>
						<span>{selectedAlbumIds.length === data.albums.length ? 'Deselect All' : 'Select All'} ({data.albums.length})</span>
					</button>

					{#if selectedAlbumIds.length > 0}
						<span class="text-xs text-neutral-400">
							<strong class="text-emerald-400 font-bold">{selectedAlbumIds.length}</strong> of {data.albums.length} selected
						</span>
					{/if}
				</div>

				{#if selectedAlbumIds.length > 0}
					<div class="flex items-center gap-2">
						<button
							type="button"
							onclick={() => (selectedAlbumIds = [])}
							class="text-xs text-neutral-400 hover:text-neutral-200 transition px-2 py-1 cursor-pointer"
						>
							Clear selection
						</button>
						{#if selectedAlbumIds.length >= 2}
							<button
								type="button"
								onclick={handleBatchMerge}
								disabled={isBatchMerging || isBatchDeleting}
								class="flex items-center gap-1.5 rounded-lg bg-amber-600/90 hover:bg-amber-600 text-white px-3 py-1 text-xs font-semibold shadow-md shadow-amber-950/30 transition disabled:opacity-50 cursor-pointer"
								title="Merge selected albums and keep the highest quality audio tracks"
							>
								<Layers class="h-3.5 w-3.5" />
								<span>{isBatchMerging ? 'Merging...' : `Merge Selected (${selectedAlbumIds.length})`}</span>
							</button>
						{/if}
						<button
							type="button"
							onclick={handleBatchDelete}
							disabled={isBatchDeleting}
							class="flex items-center gap-1.5 rounded-lg bg-rose-600/90 hover:bg-rose-600 text-white px-3 py-1 text-xs font-semibold shadow-md shadow-rose-950/30 transition disabled:opacity-50 cursor-pointer"
							title="Remove selected albums from Vault"
						>
							{#if isBatchDeleting}
								<div class="h-3 w-3 animate-spin rounded-full border-2 border-white border-t-transparent"></div>
								<span>Removing...</span>
							{:else}
								<Trash2 class="h-3.5 w-3.5" />
								<span>Remove Selected ({selectedAlbumIds.length})</span>
							{/if}
						</button>
					</div>
				{/if}
			</div>

			<section class="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6">
				{#each data.albums as album (album.id)}
					<AlbumCard
						{album}
						selected={selectedAlbumIds.includes(album.id)}
						selectionMode={selectedAlbumIds.length > 0}
						onToggleSelect={toggleAlbumSelect}
						onAlbumDeleted={(id) => {
							selectedAlbumIds = selectedAlbumIds.filter((x) => x !== id);
							invalidateAll();
						}}
					/>
				{/each}
			</section>
		{:else}
			<!-- Empty State -->
			<section class="flex flex-col items-center justify-center rounded-3xl border border-dashed border-neutral-800 bg-neutral-900/20 py-20 text-center">
				<div class="flex h-16 w-16 items-center justify-center rounded-2xl bg-neutral-800/80 text-emerald-400 mb-4">
					<Disc3 class="h-8 w-8" />
				</div>
				<h3 class="text-lg font-bold text-neutral-100">
					{#if data.searchQuery || data.activeFilter !== 'all' || selectedFormat !== 'all' || selectedCensorship !== 'all' || selectedLyrics !== 'all'}
						No albums matching your criteria
					{:else}
						Your Trax Vault is empty
					{/if}
				</h3>
				<p class="mt-1 max-w-sm text-sm text-neutral-400">
					{#if data.searchQuery || data.activeFilter !== 'all' || selectedFormat !== 'all' || selectedCensorship !== 'all' || selectedLyrics !== 'all'}
						Try adjusting search terms (e.g. !flac, censored) or clear the filter.
					{:else}
						Start tracking your collection by scanning your music library or adding albums.
					{/if}
				</p>
				<div class="mt-6 flex items-center gap-3">
					{#if data.searchQuery || data.activeFilter !== 'all' || selectedFormat !== 'all' || selectedCensorship !== 'all' || selectedLyrics !== 'all'}
						<button
							type="button"
							onclick={resetAll}
							class="rounded-xl border border-neutral-700 bg-neutral-800 px-4 py-2 text-sm font-semibold text-neutral-200 hover:bg-neutral-700"
						>
							Reset Filters
						</button>
					{:else}
						<a
							href="/scan"
							class="flex items-center gap-2 rounded-xl bg-emerald-600 px-5 py-2.5 text-sm font-semibold text-white shadow-lg shadow-emerald-600/30 transition hover:bg-emerald-500"
						>
							<Plus class="h-4 w-4" />
							Scan Music Files
						</a>
					{/if}
				</div>
			</section>
		{/if}

	<!-- VIEW 2: SINGLES VIEW (Grouped by artist, with individual cover art) -->
	{:else if currentView === 'singles'}
		{#if groupedSingles.length > 0}
			<section class="space-y-4">
				{#each groupedSingles as group (group.artist.toLowerCase())}
					{@const isCollapsed = !!collapsedSingleArtists[group.artist.toLowerCase()]}
					<div class="rounded-2xl border border-neutral-800/80 bg-neutral-900/30 overflow-hidden">
						<div class="flex items-center justify-between gap-3 px-4 py-3 bg-neutral-900/60 border-b {isCollapsed ? 'border-transparent' : 'border-neutral-800/70'}">
							<button
								type="button"
								onclick={() => toggleSingleArtistGroup(group.artist)}
								class="flex items-center gap-3 min-w-0 flex-1 text-left cursor-pointer group"
							>
								{#if isCollapsed}
									<ChevronRight class="h-4 w-4 text-neutral-500 group-hover:text-neutral-200 shrink-0 transition" />
								{:else}
									<ChevronDown class="h-4 w-4 text-neutral-400 group-hover:text-neutral-200 shrink-0 transition" />
								{/if}
								<div class="h-9 w-9 rounded-full overflow-hidden bg-neutral-800 border border-neutral-700/80 shrink-0 flex items-center justify-center">
									<img
										src="/api/artists/{encodeURIComponent(group.artist)}/avatar"
										alt={group.artist}
										class="h-full w-full object-cover"
										onerror={(e) => {
											(e.currentTarget as HTMLImageElement).style.display = 'none';
										}}
									/>
									<User class="h-4 w-4 text-neutral-500" />
								</div>
								<div class="min-w-0">
									<div class="text-sm font-bold text-white group-hover:text-emerald-300 truncate transition">
										{group.artist}
									</div>
									<div class="text-[11px] text-neutral-400">
										{group.tracks.length} {group.tracks.length === 1 ? 'single' : 'singles'}
									</div>
								</div>
							</button>

							<div class="flex items-center gap-1.5 shrink-0">
								<a
									href="/tagger?albumId={group.albumId}"
									class="flex items-center gap-1.5 rounded-lg border border-neutral-800 bg-neutral-950/70 hover:bg-neutral-800 px-2.5 py-1.5 text-[11px] font-semibold text-neutral-300 hover:text-emerald-300 transition"
									title="Tag {group.artist}'s singles in Tagger"
								>
									<Sparkles class="h-3.5 w-3.5" />
									<span class="hidden sm:inline">Tag Singles</span>
								</a>
							</div>
						</div>

						{#if !isCollapsed}
							<div class="p-3 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
								{#each group.tracks as single (single.id)}
									{@const singleCover = single.cover_url || single.album_cover_url}
									<div class="group rounded-xl border border-neutral-800/90 bg-neutral-900/60 hover:bg-neutral-900 hover:border-neutral-700 p-2.5 flex items-center gap-3 transition shadow-sm">
										<a
											href="/player?trackId={single.id}&albumId={single.album_id}"
											class="relative h-12 w-12 rounded-lg overflow-hidden bg-neutral-950 border border-neutral-800 shrink-0 flex items-center justify-center group/art"
											title="Play single"
										>
											{#if singleCover}
												<img src={singleCover} alt={single.title} class="h-full w-full object-cover group-hover/art:scale-105 transition duration-300" />
											{:else}
												<Disc3 class="h-5 w-5 text-neutral-600" />
											{/if}
										</a>

										<div class="min-w-0 flex-1">
											<a
												href="/player?trackId={single.id}&albumId={single.album_id}"
												class="block text-sm font-bold text-white hover:text-emerald-400 truncate transition"
												title={single.title}
											>
												{single.title}
											</a>
											<div class="mt-1 flex flex-wrap items-center gap-1.5 text-[10px]">
												<span class="px-1.5 py-0.5 rounded font-bold border {getFormatBadgeClass(single.format)}">
													{single.format}{#if single.bitrate_kbps} • {single.bitrate_kbps}k{/if}
												</span>
												{#if single.duration_ms}
													<span class="text-neutral-500 font-mono">{formatDuration(single.duration_ms)}</span>
												{/if}
												{#if single.needs_attention === 1}
													<span class="px-1.5 py-0.5 rounded font-bold bg-amber-950/70 text-amber-300 border border-amber-700/50">
														Needs Fix
													</span>
												{/if}
											</div>
										</div>

										<div class="flex items-center gap-1 shrink-0">
											<a
												href="/tagger?albumId={single.album_id}"
												class="p-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 text-neutral-300 hover:text-emerald-300 transition"
												title="Tag in Tagger (Singles Mode)"
											>
												<Sparkles class="h-3.5 w-3.5" />
											</a>
											<a
												href="/lrc-maker?trackId={single.id}"
												class="p-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 text-neutral-300 hover:text-emerald-300 transition"
												title="Edit Lyrics in LRC Maker"
											>
												<FileText class="h-3.5 w-3.5" />
											</a>
											<button
												type="button"
												onclick={() => removeTrackFromVault(single.id, single.title)}
												class="p-1.5 rounded-lg bg-rose-950/40 hover:bg-rose-900 border border-rose-800/40 text-rose-300 hover:text-white transition cursor-pointer"
												title="Remove single from Vault"
											>
												<Trash2 class="h-3.5 w-3.5" />
											</button>
										</div>
									</div>
								{/each}
							</div>
						{/if}
					</div>
				{/each}
			</section>
		{:else}
			<section class="flex flex-col items-center justify-center rounded-3xl border border-dashed border-neutral-800 bg-neutral-900/20 py-16 text-center">
				<div class="flex h-14 w-14 items-center justify-center rounded-2xl bg-neutral-800/80 text-emerald-400 mb-3">
					<Music class="h-7 w-7" />
				</div>
				<h3 class="text-base font-bold text-neutral-100">No singles found</h3>
				<p class="mt-1 max-w-sm text-xs text-neutral-400">
					Add singles via Batch yt-dlp or Scanner (Import as Singles) and they will appear here with their own cover art.
				</p>
			</section>
		{/if}

	<!-- VIEW 3: SONG FILES VIEW (Show all files matching !flac, etc.) -->
	{:else}
		{#if tracksList.length > 0}
			<section class="space-y-3">
				<div class="flex items-center justify-between text-xs text-neutral-400 px-1">
					<span>
						Showing <strong class="text-white font-bold">{tracksList.length}</strong> matching song {tracksList.length === 1 ? 'file' : 'files'}
					</span>
					<span class="text-neutral-500">
						1-click quick update or jump into the album
					</span>
				</div>

				<div class="rounded-2xl border border-neutral-800 bg-neutral-900/40 divide-y divide-neutral-800/80 overflow-hidden">
					{#each tracksList as track (track.id)}
						<div class="flex flex-col lg:flex-row lg:items-center justify-between gap-3 p-3.5 transition hover:bg-neutral-900/80 {track.needs_attention ? 'border-l-4 border-l-amber-500/80 bg-amber-500/[0.02]' : ''}">
							<!-- Track info with thumbnail -->
							<div class="flex items-center gap-3 min-w-0 flex-1">
								<a
									href="/album/{track.album_id}"
									class="relative aspect-square h-12 w-12 shrink-0 overflow-hidden rounded-xl bg-neutral-950 border border-neutral-800 hover:border-emerald-500 transition"
									title="View album: {track.album_title}"
								>
									{#if track.album_cover_url}
										<img
											src={track.album_cover_url}
											alt={track.album_title}
											class="h-full w-full object-cover"
											onerror={(e) => { (e.currentTarget as HTMLElement).style.display = 'none'; }}
										/>
									{:else}
										<div class="flex h-full w-full items-center justify-center text-neutral-600">
											<Disc class="h-6 w-6 opacity-40" />
										</div>
									{/if}
								</a>

								<div class="min-w-0 flex-1">
									<div class="flex items-center gap-2">
										<span class="truncate font-bold text-sm text-neutral-100" title={track.title}>
											{track.title}
										</span>
										{#if track.needs_attention}
											<span
												class="inline-flex items-center gap-1 rounded bg-amber-500/10 px-1.5 py-0.5 text-[10px] font-medium text-amber-400 border border-amber-500/30"
												title="Needs fix"
											>
												<AlertTriangle class="h-3 w-3" />
												Needs Fix
											</span>
										{/if}
										<span class="text-xs text-neutral-500 font-mono">
											#{track.track_number}
										</span>
									</div>

									<div class="flex items-center gap-2 text-xs text-neutral-400 mt-0.5">
										<span class="truncate text-neutral-300">
											{track.artist || track.album_artist || 'Unknown Artist'}
										</span>
										<span>•</span>
										<a
											href="/album/{track.album_id}"
											class="truncate hover:text-emerald-300 transition text-neutral-400"
											title="Open album"
										>
											{track.album_title}
										</a>
										{#if track.duration_ms}
											<span>•</span>
											<span class="font-mono text-neutral-500">{formatDuration(track.duration_ms)}</span>
										{/if}
									</div>
								</div>
							</div>

							<!-- Badges & Controls -->
							<div class="flex flex-wrap items-center gap-2 lg:justify-end">
								<!-- Format Badge -->
								<span class="rounded-lg border px-2.5 py-0.5 text-xs font-semibold uppercase {getFormatBadgeClass(track.format)}">
									{track.format}
								</span>

								<!-- Quality Badge -->
								<span class="rounded-lg border px-2 py-0.5 text-xs font-medium {QUALITY_OPTIONS.find(q => q.value === track.quality_rating)?.color}">
									{track.quality_rating}
								</span>

								<!-- Censorship Badge -->
								<span class="inline-flex items-center gap-1 rounded-lg border px-2 py-0.5 text-xs font-medium {CENSORSHIP_OPTIONS.find(c => c.value === track.censorship)?.color || 'text-neutral-400 border-neutral-800'}">
									{#if track.censorship === 'censored'}
										<ShieldAlert class="h-3 w-3 text-rose-400" />
										<span>Censored</span>
									{:else if track.censorship === 'explicit'}
										<span class="font-bold text-amber-300">E</span>
										<span>Explicit</span>
									{:else if track.censorship === 'clean_original'}
										<span>Clean</span>
									{:else if track.censorship === 'instrumental'}
										<span>Inst.</span>
									{:else}
										<span class="text-neutral-400">Unknown</span>
									{/if}
								</span>

								<!-- Lyrics Badge -->
								<span class="inline-flex items-center gap-1 rounded-lg border px-2 py-0.5 text-xs font-medium {LYRICS_OPTIONS.find(l => l.value === track.lyrics)?.color}">
									{#if track.lyrics === 'synced_lrc'}
										<CheckCircle2 class="h-3 w-3 text-emerald-400" />
										<span>Synced LRC</span>
									{:else if track.lyrics === 'censored_lrc'}
										<TriangleAlert class="h-3 w-3 text-orange-400" />
										<span>Censored LRC</span>
									{:else if track.lyrics === 'unsynced_lrc'}
										<FileText class="h-3 w-3 text-amber-300" />
										<span>Unsynced LRC</span>
									{:else if track.lyrics === 'plain_txt'}
										<FileText class="h-3 w-3 text-sky-400" />
										<span>Plain TXT</span>
									{:else if track.lyrics === 'instrumental'}
										<span class="font-serif">♪</span>
										<span>Instrumental</span>
									{:else}
										<TriangleAlert class="h-3 w-3 text-rose-400" />
										<span>No Lyrics</span>
									{/if}
								</span>

								<!-- 1-Click Upgrade / Actions -->
								<div class="flex items-center gap-1.5 border-l border-neutral-800 pl-2 ml-1">
									{#if track.format !== 'FLAC'}
										<button
											type="button"
											onclick={() => quickFixTrack(track.id, { format: 'FLAC', quality_rating: 'good' })}
											class="rounded-lg bg-teal-950/80 hover:bg-teal-900 border border-teal-700/80 px-2 py-0.5 text-xs font-semibold text-teal-300 transition"
											title="Upgrade to FLAC lossless"
										>
											+ FLAC
										</button>
									{/if}

									<a
										href="/album/{track.album_id}"
										class="rounded-lg bg-neutral-800 p-1.5 text-neutral-400 hover:text-white hover:bg-neutral-700"
										title="Open Album"
									>
										<ArrowRight class="h-3.5 w-3.5" />
									</a>

									<button
										type="button"
										onclick={() => removeTrackFromVault(track.id, track.title)}
										class="rounded-lg bg-neutral-800 p-1.5 text-neutral-400 hover:text-rose-400 hover:bg-neutral-700 transition"
										title="Remove song from Vault (keeps audio file on disk)"
									>
										<Trash2 class="h-3.5 w-3.5" />
									</button>
								</div>
							</div>
						</div>
					{/each}
				</div>
			</section>
		{:else}
			<section class="flex flex-col items-center justify-center rounded-3xl border border-dashed border-neutral-800 bg-neutral-900/20 py-20 text-center">
				<div class="flex h-16 w-16 items-center justify-center rounded-2xl bg-neutral-800/80 text-emerald-400 mb-4">
					<ListMusic class="h-8 w-8" />
				</div>
				<h3 class="text-lg font-bold text-neutral-100">
					No song files matching your criteria
				</h3>
				<p class="mt-1 max-w-sm text-sm text-neutral-400">
					Try clearing the search or filters to see all songs.
				</p>
				<button
					type="button"
					onclick={resetAll}
					class="mt-6 rounded-xl border border-neutral-700 bg-neutral-800 px-4 py-2 text-sm font-semibold text-neutral-200 hover:bg-neutral-700"
				>
					Reset Filters
				</button>
			</section>
		{/if}
	{/if}

	<!-- Floating Batch Actions Dock (shows when items are selected) -->
	{#if selectedAlbumIds.length > 0 && currentView === 'albums'}
		<div class="fixed {player.currentTrack ? 'bottom-20 sm:bottom-22' : 'bottom-6'} inset-x-0 z-40 flex justify-center px-4 pointer-events-none">
			<div class="pointer-events-auto flex items-center gap-3 rounded-2xl border border-neutral-700/80 bg-neutral-900/95 px-4 py-3 shadow-2xl backdrop-blur-xl">
				<div class="flex items-center gap-2 border-r border-neutral-800 pr-3">
					<span class="flex h-6 w-6 items-center justify-center rounded-full bg-emerald-500/20 text-xs font-bold text-emerald-400 border border-emerald-500/40">
						{selectedAlbumIds.length}
					</span>
					<span class="text-xs font-medium text-neutral-200">
						{selectedAlbumIds.length === 1 ? 'album selected' : 'albums selected'}
					</span>
				</div>

				<button
					type="button"
					onclick={toggleSelectAll}
					class="text-xs text-neutral-400 hover:text-white transition cursor-pointer"
				>
					{selectedAlbumIds.length === data.albums.length ? 'Deselect All' : 'Select All'}
				</button>

				<button
					type="button"
					onclick={() => (selectedAlbumIds = [])}
					class="text-xs text-neutral-400 hover:text-white transition cursor-pointer"
				>
					Clear
				</button>

				{#if selectedAlbumIds.length >= 2}
					<button
						type="button"
						onclick={handleBatchMerge}
						disabled={isBatchMerging || isBatchDeleting}
						class="flex items-center gap-1.5 rounded-xl bg-amber-600 hover:bg-amber-500 px-3.5 py-1.5 text-xs font-bold text-white shadow-lg shadow-amber-950/50 transition disabled:opacity-50 cursor-pointer"
					>
						<Layers class="h-4 w-4" />
						<span>{isBatchMerging ? 'Merging...' : 'Merge Albums'}</span>
					</button>
				{/if}

				<button
					type="button"
					onclick={handleBatchDelete}
					disabled={isBatchDeleting}
					class="flex items-center gap-1.5 rounded-xl bg-rose-600 hover:bg-rose-500 px-3.5 py-1.5 text-xs font-bold text-white shadow-lg shadow-rose-950/50 transition disabled:opacity-50 cursor-pointer"
				>
					{#if isBatchDeleting}
						<div class="h-3.5 w-3.5 animate-spin rounded-full border-2 border-white border-t-transparent"></div>
						<span>Removing...</span>
					{:else}
						<Trash2 class="h-4 w-4" />
						<span>Remove from Vault</span>
					{/if}
				</button>
			</div>
		</div>
	{/if}

	<MergeAlbumsModal
		bind:isOpen={showBatchMergeModal}
		initialPrimaryAlbum={mergeModalPrimaryAlbum}
		initialSecondaryAlbum={mergeModalSecondaryAlbum}
		allAlbums={data.albums}
		onmerged={async () => {
			selectedAlbumIds = [];
			await invalidateAll();
		}}
	/>

	<QuickUploadModal bind:open={showUploadModal} />
</div>
