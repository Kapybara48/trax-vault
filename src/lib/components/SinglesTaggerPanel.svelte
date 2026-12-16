<script lang="ts">
	import {
		Search,
		Sparkles,
		Loader2,
		CheckCircle2,
		AlertCircle,
		Plus,
		Trash2,
		Save,
		Music,
		Check
	} from '@lucide/svelte';
	import CustomSelect from '$lib/components/CustomSelect.svelte';
	import CustomToggle from '$lib/components/CustomToggle.svelte';
	import { formatDuration } from '$lib/utils.js';

	export interface SinglesPoolItem {
		mbid: string;
		title: string;
		artist: string;
		year: number | null;
		duration_ms: number | null;
		release_title: string | null;
		release_mbid: string | null;
		cover_url: string | null;
	}

	export interface LocalSingleTrack {
		key: string;
		trackId?: number | null;
		filePath?: string | null;
		filename?: string;
		title: string;
		artist: string;
		duration_ms?: number | null;
		trackNumber: number;
	}

	interface Props {
		mode: 'albums' | 'folders';
		albumId?: number | null;
		folderPath?: string | null;
		albumTitle: string;
		albumArtist: string;
		onApplied?: () => Promise<void> | void;
	}

	let { mode, albumId = null, folderPath = null, albumTitle, albumArtist, onApplied }: Props = $props();

	// Local tracks loaded from the currently selected album or folder
	let localTracks = $state<LocalSingleTrack[]>([]);
	let loadingLocal = $state(false);
	let localLoadError = $state<string | null>(null);

	// MusicBrainz Singles Pool
	let searchArtist = $state('');
	let searchSongQuery = $state('');
	let singlesOnlyFilter = $state(true);
	let isSearchingPool = $state(false);
	let poolItems = $state<SinglesPoolItem[]>([]);
	let poolTotalCount = $state(0);
	let poolOffset = $state(0);
	let poolHasMore = $state(false);
	let poolError = $state<string | null>(null);

	// Assignment map: localTrack.key -> selected pool mbid (or '')
	let assignments = $state<Record<string, string>>({});
	let selectedKeys = $state<Set<string>>(new Set());

	// Apply state
	let writeToDisk = $state(true);
	let renameFiles = $state(false);
	let isApplying = $state(false);
	let applyStatus = $state<{ type: 'success' | 'error'; text: string } | null>(null);

	// Sync searchArtist & load local tracks whenever the active album/folder changes
	$effect(() => {
		const targetMode = mode;
		const targetAlbumId = albumId;
		const targetFolderPath = folderPath;
		const defaultArtist = albumArtist;

		searchArtist = defaultArtist && defaultArtist !== 'Unknown Artist' ? defaultArtist : '';
		applyStatus = null;
		loadLocalTracks(targetMode, targetAlbumId, targetFolderPath);
	});

	async function loadLocalTracks(
		targetMode: 'albums' | 'folders',
		targetAlbumId: number | null,
		targetFolderPath: string | null
	) {
		loadingLocal = true;
		localLoadError = null;
		localTracks = [];
		assignments = {};
		selectedKeys = new Set();

		try {
			if (targetMode === 'albums' && targetAlbumId) {
				const res = await fetch(`/api/albums/${targetAlbumId}`);
				if (!res.ok) throw new Error('Failed to load album tracks');
				const json = await res.json();
				const list = Array.isArray(json.tracks) ? json.tracks : [];
				localTracks = list.map((t: any, idx: number) => ({
					key: `track-${t.id}`,
					trackId: t.id,
					filePath: t.file_path || null,
					filename: t.file_path ? t.file_path.split(/[/\\]/).pop() : t.title,
					title: t.title || `Track ${idx + 1}`,
					artist: t.artist || albumArtist || 'Unknown Artist',
					duration_ms: t.duration_ms || null,
					trackNumber: t.track_number || idx + 1
				}));
			} else if (targetMode === 'folders' && targetFolderPath) {
				const res = await fetch(`/api/tagger/folder/match?path=${encodeURIComponent(targetFolderPath)}`);
				if (!res.ok) throw new Error('Failed to load folder files');
				const json = await res.json();
				const files = Array.isArray(json.localFiles)
					? json.localFiles
					: Array.isArray(json.tracks)
						? json.tracks
						: [];
				localTracks = files.map((f: any, idx: number) => ({
					key: `file-${f.file_path || idx}`,
					trackId: null,
					filePath: f.file_path || null,
					filename: f.filename || (f.file_path ? f.file_path.split(/[/\\]/).pop() : f.title),
					title: f.title || f.filename || `Track ${idx + 1}`,
					artist: f.artist || albumArtist || 'Unknown Artist',
					duration_ms: f.duration_ms || null,
					trackNumber: f.track_number || idx + 1
				}));
			}
		} catch (err: any) {
			localLoadError = err?.message || 'Could not load tracks';
		} finally {
			loadingLocal = false;
		}
	}

	async function fetchPool(append: boolean) {
		if (!searchArtist.trim() && !searchSongQuery.trim()) return;
		isSearchingPool = true;
		poolError = null;
		const nextOffset = append ? poolOffset : 0;

		try {
			const params = new URLSearchParams();
			if (searchArtist.trim()) params.set('artist', searchArtist.trim());
			if (searchSongQuery.trim()) params.set('q', searchSongQuery.trim());
			params.set('limit', '25');
			params.set('offset', String(nextOffset));
			params.set('singlesOnly', singlesOnlyFilter ? 'true' : 'false');

			const res = await fetch(`/api/tagger/singles/search?${params.toString()}`);
			const json = await res.json();
			if (!res.ok) {
				poolError = json.error || 'MusicBrainz search failed';
				return;
			}

			const incoming: SinglesPoolItem[] = Array.isArray(json.recordings) ? json.recordings : [];
			if (append) {
				const existingIds = new Set(poolItems.map((p) => p.mbid));
				const merged = [...poolItems];
				for (const item of incoming) {
					if (!existingIds.has(item.mbid)) {
						merged.push(item);
						existingIds.add(item.mbid);
					}
				}
				poolItems = merged;
			} else {
				poolItems = incoming;
			}

			poolTotalCount = json.totalCount || poolItems.length;
			poolOffset = nextOffset + 25;
			poolHasMore = Boolean(json.hasMore);
		} catch (err: any) {
			poolError = err?.message || 'Network error searching MusicBrainz';
		} finally {
			isSearchingPool = false;
		}
	}

	function normalize(str: string): string {
		return (str || '')
			.toLowerCase()
			.replace(/\.[^.]+$/, '')
			.replace(/^\d+\s*[-._)]\s*/, '')
			.replace(/\([^)]*(official|audio|video|lyric|hd|4k|remaster)[^)]*\)/gi, '')
			.replace(/\[[^\]]*(official|audio|video|lyric|hd|4k|remaster)[^\]]*\]/gi, '')
			.replace(/[^a-z0-9\s]/g, ' ')
			.replace(/\s+/g, ' ')
			.trim();
	}

	function scoreMatch(local: LocalSingleTrack, candidate: SinglesPoolItem): number {
		const a = normalize(local.title || local.filename || '');
		const b = normalize(candidate.title);
		if (!a || !b) return 0;
		if (a === b) return 1.0;
		if (a.includes(b) || b.includes(a)) return 0.85;

		const tokensA = new Set(a.split(' ').filter(Boolean));
		const tokensB = new Set(b.split(' ').filter(Boolean));
		let overlap = 0;
		for (const t of tokensA) {
			if (tokensB.has(t)) overlap++;
		}
		const dice = (2 * overlap) / (tokensA.size + tokensB.size);

		let durationBonus = 0;
		if (local.duration_ms && candidate.duration_ms) {
			const diffSec = Math.abs(local.duration_ms - candidate.duration_ms) / 1000;
			if (diffSec <= 4) durationBonus = 0.15;
			else if (diffSec <= 10) durationBonus = 0.05;
		}

		return Math.min(0.98, dice + durationBonus);
	}

	function autoMatchAllFromPool() {
		if (poolItems.length === 0 || localTracks.length === 0) return;
		const nextAssignments: Record<string, string> = { ...assignments };
		const nextSelected = new Set(selectedKeys);

		for (const local of localTracks) {
			let bestItem: SinglesPoolItem | null = null;
			let bestScore = 0;
			for (const cand of poolItems) {
				const s = scoreMatch(local, cand);
				if (s > bestScore) {
					bestScore = s;
					bestItem = cand;
				}
			}
			if (bestItem && bestScore >= 0.55) {
				nextAssignments[local.key] = bestItem.mbid;
				nextSelected.add(local.key);
			}
		}

		assignments = nextAssignments;
		selectedKeys = nextSelected;
	}

	function setTrackAssignment(trackKey: string, mbid: string) {
		assignments = { ...assignments, [trackKey]: mbid };
		const next = new Set(selectedKeys);
		if (mbid) next.add(trackKey);
		else next.delete(trackKey);
		selectedKeys = next;
	}

	function toggleTrackSelected(trackKey: string) {
		const next = new Set(selectedKeys);
		if (next.has(trackKey)) next.delete(trackKey);
		else next.add(trackKey);
		selectedKeys = next;
	}

	const poolOptions = $derived.by(() => {
		const opts: Array<{ value: string; label: string }> = [
			{ value: '', label: '— Unassigned (skip) —' }
		];
		for (const p of poolItems) {
			const yr = p.year ? ` (${p.year})` : '';
			const dur = p.duration_ms ? ` [${formatDuration(p.duration_ms)}]` : '';
			opts.push({
				value: p.mbid,
				label: `${p.title} — ${p.artist}${yr}${dur}`
			});
		}
		return opts;
	});

	const assignedReadyCount = $derived(
		localTracks.filter((t) => selectedKeys.has(t.key) && Boolean(assignments[t.key])).length
	);

	async function applyAssignedTags() {
		const toApply = localTracks
			.filter((t) => selectedKeys.has(t.key) && Boolean(assignments[t.key]))
			.map((t, idx) => {
				const matched = poolItems.find((p) => p.mbid === assignments[t.key]);
				if (!matched) return null;
				return {
					trackId: t.trackId ?? null,
					filePath: t.filePath ?? null,
					title: matched.title,
					artist: matched.artist,
					year: matched.year,
					trackNumber: t.trackNumber || idx + 1
				};
			})
			.filter((x): x is NonNullable<typeof x> => x !== null);

		if (toApply.length === 0 || isApplying) return;

		isApplying = true;
		applyStatus = null;

		try {
			const res = await fetch('/api/tagger/singles/apply', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					albumId,
					albumTitle: 'Singles',
					albumArtist: albumArtist || searchArtist.trim() || 'Unknown Artist',
					writeToDisk,
					renameFiles,
					items: toApply
				})
			});
			const json = await res.json();
			if (!res.ok) {
				applyStatus = { type: 'error', text: json.error || 'Failed to apply tags' };
				return;
			}
			const errNote = json.errors?.length ? ` (${json.errors.length} warnings)` : '';
			applyStatus = {
				type: 'success',
				text: `Tagged ${json.updatedCount} single${json.updatedCount === 1 ? '' : 's'} with Album="Singles"${errNote}!`
			};
			await loadLocalTracks(mode, albumId, folderPath);
			if (onApplied) await onApplied();
		} catch (err: any) {
			applyStatus = { type: 'error', text: err?.message || 'Network error applying tags' };
		} finally {
			isApplying = false;
		}
	}
</script>

<div class="flex-1 min-h-0 flex flex-col gap-3 overflow-hidden">
	<!-- Top: MusicBrainz Singles Pool Loader -->
	<div class="rounded-2xl border border-neutral-800 bg-neutral-900/60 p-3.5 shrink-0 space-y-2.5">
		<div class="flex flex-wrap items-center justify-between gap-2">
			<div class="flex items-center gap-2">
				<Sparkles class="w-4 h-4 text-emerald-400" />
				<span class="text-xs font-bold text-white">MusicBrainz Singles Metadata Pool</span>
				{#if poolItems.length > 0}
					<span class="px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-950 text-emerald-300 border border-emerald-700/50">
						{poolItems.length} loaded{#if poolTotalCount > poolItems.length} of {poolTotalCount}{/if}
					</span>
				{/if}
			</div>

			<div class="flex items-center gap-2">
				<CustomToggle
					checked={singlesOnlyFilter}
					onchange={(v) => (singlesOnlyFilter = v)}
					label="Singles only"
				/>
				{#if poolItems.length > 0}
					<button
						type="button"
						onclick={() => {
							poolItems = [];
							poolOffset = 0;
							poolHasMore = false;
							poolTotalCount = 0;
						}}
						class="inline-flex items-center gap-1 px-2 py-1 rounded-lg bg-neutral-800 hover:bg-neutral-700 text-[11px] font-semibold text-neutral-400 hover:text-white transition cursor-pointer"
						title="Clear loaded singles pool"
					>
						<Trash2 class="w-3 h-3" />
						<span>Clear Pool</span>
					</button>
				{/if}
			</div>
		</div>

		<div class="flex flex-wrap items-center gap-2">
			<input
				type="text"
				bind:value={searchArtist}
				onkeydown={(e) => e.key === 'Enter' && fetchPool(false)}
				placeholder="Artist name (e.g. Daft Punk)"
				class="flex-1 min-w-[160px] rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
			/>
			<input
				type="text"
				bind:value={searchSongQuery}
				onkeydown={(e) => e.key === 'Enter' && fetchPool(true)}
				placeholder="Optional song title filter..."
				class="flex-1 min-w-[160px] rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
			/>
			<button
				type="button"
				onclick={() => fetchPool(false)}
				disabled={isSearchingPool || (!searchArtist.trim() && !searchSongQuery.trim())}
				class="inline-flex items-center gap-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-500 px-3.5 py-1.5 text-xs font-bold text-white transition cursor-pointer disabled:opacity-50"
			>
				{#if isSearchingPool}
					<Loader2 class="w-3.5 h-3.5 animate-spin" />
					<span>Loading...</span>
				{:else}
					<Search class="w-3.5 h-3.5" />
					<span>Load Singles</span>
				{/if}
			</button>
			{#if poolItems.length > 0}
				<button
					type="button"
					onclick={() => fetchPool(true)}
					disabled={isSearchingPool}
					class="inline-flex items-center gap-1 rounded-xl bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 px-3 py-1.5 text-xs font-semibold text-neutral-200 transition cursor-pointer disabled:opacity-50"
					title="Append more singles from MusicBrainz into your current pool"
				>
					<Plus class="w-3.5 h-3.5 text-emerald-400" />
					<span>{poolHasMore ? 'Load More (+25)' : 'Add Search to Pool'}</span>
				</button>
				<button
					type="button"
					onclick={autoMatchAllFromPool}
					disabled={localTracks.length === 0}
					class="inline-flex items-center gap-1.5 rounded-xl bg-amber-600/90 hover:bg-amber-500 px-3 py-1.5 text-xs font-bold text-neutral-950 transition cursor-pointer disabled:opacity-50"
				>
					<Sparkles class="w-3.5 h-3.5" />
					<span>Auto-Match All</span>
				</button>
			{/if}
		</div>

		{#if poolError}
			<div class="rounded-lg bg-rose-950/60 border border-rose-700/50 px-3 py-1.5 text-xs text-rose-300 flex items-center gap-2">
				<AlertCircle class="w-3.5 h-3.5 shrink-0" />
				<span>{poolError}</span>
			</div>
		{/if}
	</div>

	<!-- Middle: Side-by-Side Whole Singles Album Track Assignment -->
	<div class="flex-1 min-h-0 rounded-2xl border border-neutral-800 bg-neutral-900/50 flex flex-col overflow-hidden">
		<div class="px-4 py-2.5 border-b border-neutral-800 bg-neutral-950/60 flex items-center justify-between gap-2 shrink-0">
			<div class="flex items-center gap-2 min-w-0">
				<Music class="w-4 h-4 text-emerald-400 shrink-0" />
				<span class="text-xs font-bold text-white truncate">
					{albumTitle || 'Singles'} — {albumArtist || 'Unknown Artist'}
				</span>
				<span class="text-[11px] text-neutral-400 shrink-0">({localTracks.length} songs)</span>
			</div>
			<span class="text-[11px] font-semibold text-emerald-400 shrink-0">
				{assignedReadyCount} / {localTracks.length} assigned
			</span>
		</div>

		<div class="flex-1 overflow-y-auto divide-y divide-neutral-800/60">
			{#if loadingLocal}
				<div class="p-8 text-center text-xs text-neutral-400 flex items-center justify-center gap-2">
					<Loader2 class="w-4 h-4 animate-spin text-emerald-400" />
					<span>Loading songs...</span>
				</div>
			{:else if localLoadError}
				<div class="p-6 text-center text-xs text-rose-400">{localLoadError}</div>
			{:else if localTracks.length === 0}
				<div class="p-8 text-center text-xs text-neutral-500">
					Select an album or folder from the library sidebar to assign singles metadata.
				</div>
			{:else}
				{#each localTracks as track (track.key)}
					{@const assignedMbid = assignments[track.key] || ''}
					{@const matchedItem = assignedMbid ? poolItems.find((p) => p.mbid === assignedMbid) : null}
					{@const isChecked = selectedKeys.has(track.key) && Boolean(matchedItem)}
					<div class="px-3.5 py-2.5 flex flex-col lg:flex-row lg:items-center gap-2.5 transition {isChecked ? 'bg-emerald-950/20' : 'hover:bg-neutral-900/60'}">
						<!-- Left: Checkbox + Local Track -->
						<div class="flex items-center gap-2.5 min-w-0 lg:w-5/12">
							<button
								type="button"
								disabled={!matchedItem}
								onclick={() => toggleTrackSelected(track.key)}
								class="w-4 h-4 rounded border flex items-center justify-center shrink-0 transition cursor-pointer disabled:opacity-30 {isChecked
									? 'bg-emerald-500 border-emerald-400 text-neutral-950'
									: 'bg-neutral-950 border-neutral-600 text-transparent'}"
							>
								<Check class="w-3 h-3 stroke-[3]" />
							</button>
							<span class="w-5 text-right font-mono text-[11px] text-neutral-500 shrink-0">{track.trackNumber}</span>
							<div class="min-w-0 flex-1">
								<div class="text-xs font-semibold text-neutral-100 truncate" title={track.filename || track.title}>
									{track.title}
								</div>
								<div class="text-[10px] text-neutral-500 truncate">
									{track.artist}{#if track.duration_ms} • {formatDuration(track.duration_ms)}{/if}
								</div>
							</div>
						</div>

						<!-- Right: Assigned MusicBrainz Single Selector -->
						<div class="flex-1 min-w-0 flex items-center gap-2">
							<div class="flex-1 min-w-0">
								<CustomSelect
									value={assignedMbid}
									onchange={(val) => setTrackAssignment(track.key, String(val))}
									options={poolOptions}
									class="w-full"
								/>
							</div>
							{#if matchedItem?.year}
								<span class="shrink-0 px-2 py-0.5 rounded text-[10px] font-mono font-bold bg-neutral-800 text-neutral-300 border border-neutral-700">
									{matchedItem.year}
								</span>
							{/if}
						</div>
					</div>
				{/each}
			{/if}
		</div>
	</div>

	<!-- Bottom: Apply Bar -->
	<div class="rounded-2xl border border-neutral-800 bg-neutral-900/70 px-4 py-3 shrink-0 flex flex-wrap items-center justify-between gap-3">
		<div class="flex flex-wrap items-center gap-4">
			<CustomToggle checked={writeToDisk} onchange={(v) => (writeToDisk = v)} label="Write tags to disk (Album = Singles)" />
			<CustomToggle checked={renameFiles} onchange={(v) => (renameFiles = v)} label="Rename files (Title.ext)" />
		</div>

		<div class="flex items-center gap-3">
			{#if applyStatus}
				<span class="text-xs font-semibold flex items-center gap-1.5 {applyStatus.type === 'success' ? 'text-emerald-400' : 'text-rose-400'}">
					{#if applyStatus.type === 'success'}
						<CheckCircle2 class="w-4 h-4 shrink-0" />
					{:else}
						<AlertCircle class="w-4 h-4 shrink-0" />
					{/if}
					<span>{applyStatus.text}</span>
				</span>
			{/if}
			<button
				type="button"
				onclick={applyAssignedTags}
				disabled={assignedReadyCount === 0 || isApplying}
				class="inline-flex items-center gap-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-500 px-4 py-2 text-xs font-bold text-white shadow-lg shadow-emerald-950/40 transition cursor-pointer disabled:opacity-50"
			>
				{#if isApplying}
					<Loader2 class="w-3.5 h-3.5 animate-spin" />
					<span>Applying Tags...</span>
				{:else}
					<Save class="w-3.5 h-3.5" />
					<span>Apply Selected Tags ({assignedReadyCount})</span>
				{/if}
			</button>
		</div>
	</div>
</div>
