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
		Check,
		Pencil,
		Link2,
		Upload,
		Disc3
	} from '@lucide/svelte';
	import CustomSelect from '$lib/components/CustomSelect.svelte';
	import CustomToggle from '$lib/components/CustomToggle.svelte';
	import CoverCropModal from '$lib/components/CoverCropModal.svelte';
	import YouTubeCoverPicker from '$lib/components/YouTubeCoverPicker.svelte';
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
		cover_url?: string | null;
		manually_checked?: number;
		duration_ms?: number | null;
		trackNumber: number;
	}

	interface AssignedTrackMeta {
		mbid?: string;
		title: string;
		artist: string;
		year: number | null;
		coverUrl: string | null;
		isManual?: boolean;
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
	let hideAlreadyTagged = $state(false);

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

	// Direct MusicBrainz URL / UUID Lookup
	let mbDirectInput = $state('');
	let isLookingUpDirect = $state(false);
	let mbDirectMessage = $state<string | null>(null);

	// Persistent per-track assignments (survives pool searches!)
	let assignedMeta = $state<Record<string, AssignedTrackMeta>>({});
	let selectedKeys = $state<Set<string>>(new Set());
	let editingTrackKey = $state<string | null>(null);

	// Per-track cover cropper & upload state
	let pendingCoverTargetKey = $state<string | null>(null);
	let pendingCoverFile = $state<File | null>(null);
	let uploadingCoverKey = $state<string | null>(null);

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
		editingTrackKey = null;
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
		assignedMeta = {};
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
					cover_url: t.cover_url || null,
					manually_checked: t.manually_checked || 0,
					duration_ms: t.duration_ms || null,
					trackNumber: t.track_number || idx + 1
				}));
			} else if (targetMode === 'folders' && targetFolderPath) {
				const res = await fetch(
					`/api/tagger/singles/folder-files?folderPath=${encodeURIComponent(targetFolderPath)}`
				);
				if (!res.ok) {
					const errJson = await res.json().catch(() => ({}));
					throw new Error(errJson.error || 'Failed to load folder files');
				}
				const json = await res.json();
				const files = Array.isArray(json.files) ? json.files : [];
				localTracks = files.map((f: any, idx: number) => ({
					key: `file-${f.file_path || idx}`,
					trackId: null,
					filePath: f.file_path || null,
					filename: f.filename || (f.file_path ? f.file_path.split(/[/\\]/).pop() : f.title),
					title: f.title || f.filename || `Track ${idx + 1}`,
					artist: f.artist || json.folder_artist || albumArtist || 'Unknown Artist',
					cover_url: f.cover_url || null,
					manually_checked: 0,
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

	function mergeIntoPool(incoming: SinglesPoolItem[], replaceUnassigned: boolean) {
		// Always preserve any pool items currently referenced by existing assignments
		const assignedMbids = new Set(
			Object.values(assignedMeta)
				.map((m) => m.mbid)
				.filter((x): x is string => Boolean(x))
		);

		const base = replaceUnassigned
			? poolItems.filter((p) => assignedMbids.has(p.mbid))
			: [...poolItems];

		const existingIds = new Set(base.map((p) => p.mbid));
		for (const item of incoming) {
			if (!existingIds.has(item.mbid)) {
				base.push(item);
				existingIds.add(item.mbid);
			}
		}
		poolItems = base;
	}

	async function fetchPool(append: boolean) {
		if (!searchArtist.trim() && !searchSongQuery.trim()) return;
		isSearchingPool = true;
		poolError = null;
		mbDirectMessage = null;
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
			mergeIntoPool(incoming, !append);

			poolTotalCount = json.totalCount || poolItems.length;
			poolOffset = nextOffset + 25;
			poolHasMore = Boolean(json.hasMore);
		} catch (err: any) {
			poolError = err?.message || 'Network error searching MusicBrainz';
		} finally {
			isSearchingPool = false;
		}
	}

	async function lookupByMbUrl() {
		const trimmed = mbDirectInput.trim();
		if (!trimmed || isLookingUpDirect) return;
		isLookingUpDirect = true;
		poolError = null;
		mbDirectMessage = null;

		try {
			const res = await fetch(`/api/tagger/singles/lookup?input=${encodeURIComponent(trimmed)}`);
			const json = await res.json();
			if (!res.ok || !Array.isArray(json.recordings) || json.recordings.length === 0) {
				poolError = json.error || 'MusicBrainz item not found';
				return;
			}
			mergeIntoPool(json.recordings, false);
			mbDirectInput = '';
			mbDirectMessage = `Added ${json.recordings.length} track${json.recordings.length === 1 ? '' : 's'} to pool`;
		} catch (err: any) {
			poolError = err?.message || 'Network error looking up MusicBrainz URL';
		} finally {
			isLookingUpDirect = false;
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
		const nextAssigned: Record<string, AssignedTrackMeta> = { ...assignedMeta };
		const nextSelected = new Set(selectedKeys);

		for (const local of localTracks) {
			// Skip tracks that are already assigned or already tagged (preserve user work & existing tags!)
			if (nextAssigned[local.key] || local.manually_checked === 1) continue;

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
				nextAssigned[local.key] = {
					mbid: bestItem.mbid,
					title: bestItem.title,
					artist: bestItem.artist,
					year: bestItem.year,
					coverUrl: bestItem.cover_url,
					isManual: false
				};
				nextSelected.add(local.key);
			}
		}

		assignedMeta = nextAssigned;
		selectedKeys = nextSelected;
	}

	function assignFromPool(track: LocalSingleTrack, mbid: string) {
		const nextAssigned = { ...assignedMeta };
		const nextSelected = new Set(selectedKeys);

		if (!mbid) {
			delete nextAssigned[track.key];
			nextSelected.delete(track.key);
		} else {
			const item = poolItems.find((p) => p.mbid === mbid);
			if (item) {
				nextAssigned[track.key] = {
					mbid: item.mbid,
					title: item.title,
					artist: item.artist,
					year: item.year,
					coverUrl: item.cover_url,
					isManual: false
				};
				nextSelected.add(track.key);
			}
		}

		assignedMeta = nextAssigned;
		selectedKeys = nextSelected;
	}

	function ensureManualDraft(track: LocalSingleTrack): AssignedTrackMeta {
		if (!assignedMeta[track.key]) {
			assignedMeta = {
				...assignedMeta,
				[track.key]: {
					title: track.title,
					artist: track.artist || albumArtist || 'Unknown Artist',
					year: null,
					coverUrl: track.cover_url || null,
					isManual: true
				}
			};
			const nextSel = new Set(selectedKeys);
			nextSel.add(track.key);
			selectedKeys = nextSel;
		}
		return assignedMeta[track.key];
	}

	function updateManualField(track: LocalSingleTrack, patch: Partial<AssignedTrackMeta>) {
		const current = ensureManualDraft(track);
		assignedMeta = {
			...assignedMeta,
			[track.key]: {
				...current,
				...patch,
				isManual: true
			}
		};
		const nextSel = new Set(selectedKeys);
		nextSel.add(track.key);
		selectedKeys = nextSel;
	}

	function toggleManualEditor(track: LocalSingleTrack) {
		if (editingTrackKey === track.key) {
			editingTrackKey = null;
		} else {
			ensureManualDraft(track);
			editingTrackKey = track.key;
		}
	}

	async function uploadCroppedTrackCover(trackKey: string, file: File) {
		uploadingCoverKey = trackKey;
		try {
			const formData = new FormData();
			formData.append('file', file);
			const res = await fetch('/api/library/cover/upload', {
				method: 'POST',
				body: formData
			});
			const json = await res.json();
			if (res.ok && json.coverUrl) {
				const tr = localTracks.find((t) => t.key === trackKey);
				if (tr) {
					updateManualField(tr, { coverUrl: json.coverUrl });
				}
			}
		} finally {
			uploadingCoverKey = null;
		}
	}

	function toggleTrackSelected(trackKey: string) {
		const next = new Set(selectedKeys);
		if (next.has(trackKey)) next.delete(trackKey);
		else next.add(trackKey);
		selectedKeys = next;
	}

	const poolOptions = $derived.by(() => {
		const opts: Array<{ value: string; label: string }> = [
			{ value: '', label: '— Unassigned (keep untouched) —' }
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

	const visibleTracks = $derived(
		hideAlreadyTagged ? localTracks.filter((t) => t.manually_checked !== 1) : localTracks
	);

	const assignedReadyCount = $derived(
		localTracks.filter((t) => selectedKeys.has(t.key) && Boolean(assignedMeta[t.key]?.title?.trim())).length
	);

	async function applyAssignedTags() {
		const toApply = localTracks
			.filter((t) => selectedKeys.has(t.key) && Boolean(assignedMeta[t.key]?.title?.trim()))
			.map((t) => {
				const meta = assignedMeta[t.key];
				return {
					trackId: t.trackId ?? null,
					filePath: t.filePath ?? null,
					title: meta.title.trim(),
					artist: (meta.artist || albumArtist || 'Unknown Artist').trim(),
					year: meta.year,
					trackNumber: t.trackNumber,
					coverUrl: meta.coverUrl || null
				};
			});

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
				text: `Tagged ${json.updatedCount} single${json.updatedCount === 1 ? '' : 's'} (untouched tracks preserved)${errNote}!`
			};
			editingTrackKey = null;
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
	<!-- Top: MusicBrainz Singles Pool Loader + Direct URL Lookup -->
	<div class="rounded-2xl border border-neutral-800 bg-neutral-900/60 p-3.5 shrink-0 space-y-2.5">
		<div class="flex flex-wrap items-center justify-between gap-2">
			<div class="flex items-center gap-2">
				<Sparkles class="w-4 h-4 text-emerald-400" />
				<span class="text-xs font-bold text-white">MusicBrainz Singles Metadata Pool</span>
				{#if poolItems.length > 0}
					<span class="px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-950 text-emerald-300 border border-emerald-700/50">
						{poolItems.length} in pool{#if poolTotalCount > poolItems.length} / {poolTotalCount}{/if}
					</span>
				{/if}
			</div>

			<div class="flex items-center gap-3">
				<CustomToggle
					checked={singlesOnlyFilter}
					onchange={(v) => (singlesOnlyFilter = v)}
					label="Singles only"
				/>
				{#if poolItems.length > 0}
					<button
						type="button"
						onclick={() => {
							mergeIntoPool([], true);
							poolOffset = 0;
							poolHasMore = false;
							poolTotalCount = poolItems.length;
						}}
						class="inline-flex items-center gap-1 px-2 py-1 rounded-lg bg-neutral-800 hover:bg-neutral-700 text-[11px] font-semibold text-neutral-400 hover:text-white transition cursor-pointer"
						title="Clear unassigned items from pool (keeps assigned songs)"
					>
						<Trash2 class="w-3 h-3" />
						<span>Clear Unassigned</span>
					</button>
				{/if}
			</div>
		</div>

		<!-- Search Row -->
		<div class="flex flex-wrap items-center gap-2">
			<input
				type="text"
				bind:value={searchArtist}
				onkeydown={(e) => e.key === 'Enter' && fetchPool(false)}
				placeholder="Artist name (e.g. Daft Punk)"
				class="flex-1 min-w-[150px] rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
			/>
			<input
				type="text"
				bind:value={searchSongQuery}
				onkeydown={(e) => e.key === 'Enter' && fetchPool(true)}
				placeholder="Optional song title..."
				class="flex-1 min-w-[150px] rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
			/>
			<button
				type="button"
				onclick={() => fetchPool(false)}
				disabled={isSearchingPool || (!searchArtist.trim() && !searchSongQuery.trim())}
				class="inline-flex items-center gap-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-500 px-3 py-1.5 text-xs font-bold text-white transition cursor-pointer disabled:opacity-50"
			>
				{#if isSearchingPool}
					<Loader2 class="w-3.5 h-3.5 animate-spin" />
					<span>Loading...</span>
				{:else}
					<Search class="w-3.5 h-3.5" />
					<span>Search Pool</span>
				{/if}
			</button>
			<button
				type="button"
				onclick={() => fetchPool(true)}
				disabled={isSearchingPool || (!searchArtist.trim() && !searchSongQuery.trim())}
				class="inline-flex items-center gap-1 rounded-xl bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 px-3 py-1.5 text-xs font-semibold text-neutral-200 transition cursor-pointer disabled:opacity-50"
				title="Append search results into your current pool without removing existing items"
			>
				<Plus class="w-3.5 h-3.5 text-emerald-400" />
				<span>{poolHasMore ? 'Load More (+25)' : 'Add to Pool'}</span>
			</button>
			{#if poolItems.length > 0}
				<button
					type="button"
					onclick={autoMatchAllFromPool}
					disabled={localTracks.length === 0}
					class="inline-flex items-center gap-1.5 rounded-xl bg-amber-600/90 hover:bg-amber-500 px-3 py-1.5 text-xs font-bold text-neutral-950 transition cursor-pointer disabled:opacity-50"
					title="Auto-match unassigned & untagged songs from the loaded pool"
				>
					<Sparkles class="w-3.5 h-3.5" />
					<span>Auto-Match</span>
				</button>
			{/if}
		</div>

		<!-- Direct MusicBrainz URL / MBID Row -->
		<div class="flex flex-wrap items-center gap-2 pt-0.5">
			<div class="relative flex-1 min-w-[220px]">
				<Link2 class="absolute left-2.5 top-1/2 -translate-y-1/2 w-3.5 h-3.5 text-neutral-500" />
				<input
					type="text"
					bind:value={mbDirectInput}
					onkeydown={(e) => e.key === 'Enter' && lookupByMbUrl()}
					placeholder="Paste MusicBrainz Recording or Release URL / UUID to add directly to pool..."
					class="w-full rounded-xl border border-neutral-800 bg-neutral-950/90 pl-8 pr-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
				/>
			</div>
			<button
				type="button"
				onclick={lookupByMbUrl}
				disabled={!mbDirectInput.trim() || isLookingUpDirect}
				class="inline-flex items-center gap-1.5 rounded-xl bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 px-3 py-1.5 text-xs font-semibold text-emerald-300 transition cursor-pointer disabled:opacity-50"
			>
				{#if isLookingUpDirect}
					<Loader2 class="w-3.5 h-3.5 animate-spin" />
					<span>Fetching...</span>
				{:else}
					<Plus class="w-3.5 h-3.5" />
					<span>Add MB URL</span>
				{/if}
			</button>
			{#if mbDirectMessage}
				<span class="text-[11px] font-semibold text-emerald-400">{mbDirectMessage}</span>
			{/if}
		</div>

		{#if poolError}
			<div class="rounded-lg bg-rose-950/60 border border-rose-700/50 px-3 py-1.5 text-xs text-rose-300 flex items-center gap-2">
				<AlertCircle class="w-3.5 h-3.5 shrink-0" />
				<span>{poolError}</span>
			</div>
		{/if}
	</div>

	<!-- Middle: Side-by-Side Whole Singles Album Track Assignment + Per-Track Manual Edit & Cover -->
	<div class="flex-1 min-h-0 rounded-2xl border border-neutral-800 bg-neutral-900/50 flex flex-col overflow-hidden">
		<div class="px-4 py-2.5 border-b border-neutral-800 bg-neutral-950/60 flex flex-wrap items-center justify-between gap-2 shrink-0">
			<div class="flex items-center gap-2 min-w-0">
				<Music class="w-4 h-4 text-emerald-400 shrink-0" />
				<span class="text-xs font-bold text-white truncate">
					{albumTitle || 'Singles'} — {albumArtist || 'Unknown Artist'}
				</span>
				<span class="text-[11px] text-neutral-400 shrink-0">({visibleTracks.length}/{localTracks.length} songs)</span>
			</div>
			<div class="flex items-center gap-3 shrink-0">
				{#if mode === 'albums'}
					<CustomToggle
						checked={hideAlreadyTagged}
						onchange={(v) => (hideAlreadyTagged = v)}
						label="Hide already tagged"
					/>
				{/if}
				<span class="text-[11px] font-semibold text-emerald-400">
					{assignedReadyCount} ready to apply
				</span>
			</div>
		</div>

		<div class="flex-1 overflow-y-auto divide-y divide-neutral-800/60">
			{#if loadingLocal}
				<div class="p-8 text-center text-xs text-neutral-400 flex items-center justify-center gap-2">
					<Loader2 class="w-4 h-4 animate-spin text-emerald-400" />
					<span>Loading songs...</span>
				</div>
			{:else if localLoadError}
				<div class="p-6 text-center text-xs text-rose-400">{localLoadError}</div>
			{:else if visibleTracks.length === 0}
				<div class="p-8 text-center text-xs text-neutral-500">
					{localTracks.length > 0
						? 'All tracks are already tagged! Turn off "Hide already tagged" to view them.'
						: 'Select an album or folder from the library sidebar to assign singles metadata.'}
				</div>
			{:else}
				{#each visibleTracks as track (track.key)}
					{@const meta = assignedMeta[track.key] || null}
					{@const isChecked = selectedKeys.has(track.key) && Boolean(meta?.title?.trim())}
					{@const previewCover = meta?.coverUrl || track.cover_url || null}
					{@const isEditing = editingTrackKey === track.key}
					<div class="px-3.5 py-2.5 transition {isChecked ? 'bg-emerald-950/20' : 'hover:bg-neutral-900/60'}">
						<div class="flex flex-col lg:flex-row lg:items-center gap-2.5">
							<!-- Left: Checkbox + Per-Track Cover + Local Track Info -->
							<div class="flex items-center gap-2.5 min-w-0 lg:w-5/12">
								<button
									type="button"
									disabled={!meta}
									onclick={() => toggleTrackSelected(track.key)}
									class="w-4 h-4 rounded border flex items-center justify-center shrink-0 transition cursor-pointer disabled:opacity-30 {isChecked
										? 'bg-emerald-500 border-emerald-400 text-neutral-950'
										: 'bg-neutral-950 border-neutral-600 text-transparent'}"
								>
									<Check class="w-3 h-3 stroke-[3]" />
								</button>

								<div class="h-9 w-9 rounded-lg overflow-hidden bg-neutral-950 border border-neutral-800 shrink-0 flex items-center justify-center">
									{#if previewCover}
										<img src={previewCover} alt={meta?.title || track.title} class="w-full h-full object-cover" />
									{:else}
										<Disc3 class="w-4 h-4 text-neutral-600" />
									{/if}
								</div>

								<div class="min-w-0 flex-1">
									<div class="flex items-center gap-1.5">
										<span class="text-xs font-semibold text-neutral-100 truncate" title={track.filename || track.title}>
											{meta ? meta.title : track.title}
										</span>
										{#if track.manually_checked === 1}
											<span class="px-1.5 py-0.2 rounded text-[9px] font-bold uppercase bg-emerald-950 text-emerald-400 border border-emerald-700/50 shrink-0">
												Tagged
											</span>
										{/if}
										{#if meta?.isManual}
											<span class="px-1.5 py-0.2 rounded text-[9px] font-bold uppercase bg-amber-950 text-amber-300 border border-amber-700/50 shrink-0">
												Manual
											</span>
										{/if}
									</div>
									<div class="text-[10px] text-neutral-500 truncate">
										{meta ? meta.artist : track.artist}{#if meta?.year} • {meta.year}{/if}{#if track.duration_ms} • {formatDuration(track.duration_ms)}{/if}
									</div>
								</div>
							</div>

							<!-- Right: MusicBrainz Pool Selector + Manual Edit Button -->
							<div class="flex-1 min-w-0 flex items-center gap-2">
								<div class="flex-1 min-w-0">
									<CustomSelect
										value={meta?.mbid || ''}
										onchange={(val) => assignFromPool(track, String(val))}
										options={poolOptions}
										class="w-full"
									/>
								</div>
								<button
									type="button"
									onclick={() => toggleManualEditor(track)}
									class="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border text-xs font-semibold transition cursor-pointer shrink-0 {isEditing
										? 'bg-emerald-600 border-emerald-500 text-white'
										: 'bg-neutral-800 hover:bg-neutral-700 border-neutral-700 text-neutral-200'}"
									title="Edit title, artist, year, or set per-song cover art manually (upload or YouTube)"
								>
									<Pencil class="w-3.5 h-3.5" />
									<span>{isEditing ? 'Done' : 'Edit'}</span>
								</button>
							</div>
						</div>

						<!-- Expandable Per-Song Manual Editor & Cover Picker -->
						{#if isEditing && meta}
							<div class="mt-2.5 ml-6 p-3 rounded-xl border border-neutral-800 bg-neutral-950/80 space-y-2.5">
								<div class="grid grid-cols-1 sm:grid-cols-12 gap-2">
									<div class="sm:col-span-5">
										<label class="block text-[10px] font-semibold text-neutral-400 mb-0.5">Track Title</label>
										<input
											type="text"
											value={meta.title}
											oninput={(e) => updateManualField(track, { title: e.currentTarget.value })}
											class="w-full rounded-lg border border-neutral-700 bg-neutral-900 px-2.5 py-1.5 text-xs text-white focus:border-emerald-500 focus:outline-none"
										/>
									</div>
									<div class="sm:col-span-5">
										<label class="block text-[10px] font-semibold text-neutral-400 mb-0.5">Artist</label>
										<input
											type="text"
											value={meta.artist}
											oninput={(e) => updateManualField(track, { artist: e.currentTarget.value })}
											class="w-full rounded-lg border border-neutral-700 bg-neutral-900 px-2.5 py-1.5 text-xs text-white focus:border-emerald-500 focus:outline-none"
										/>
									</div>
									<div class="sm:col-span-2">
										<label class="block text-[10px] font-semibold text-neutral-400 mb-0.5">Year</label>
										<input
											type="number"
											value={meta.year ?? ''}
											oninput={(e) => {
												const v = parseInt(e.currentTarget.value, 10);
												updateManualField(track, { year: isNaN(v) ? null : v });
											}}
											placeholder="2024"
											class="w-full rounded-lg border border-neutral-700 bg-neutral-900 px-2.5 py-1.5 text-xs text-white focus:border-emerald-500 focus:outline-none"
										/>
									</div>
								</div>

								<!-- Per-Track Cover Art (URL + Upload + YouTube Crop) -->
								<div>
									<label class="block text-[10px] font-semibold text-neutral-400 mb-1">
										Song Cover Art (independent cover for this single)
									</label>
									<div class="flex flex-wrap items-center gap-2">
										<input
											type="text"
											value={meta.coverUrl || ''}
											oninput={(e) => updateManualField(track, { coverUrl: e.currentTarget.value.trim() || null })}
											placeholder="https://... or upload / YouTube thumbnail"
											class="flex-1 min-w-[160px] rounded-lg border border-neutral-700 bg-neutral-900 px-2.5 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
										/>
										<label class="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 text-xs font-semibold text-neutral-200 cursor-pointer transition shrink-0">
											{#if uploadingCoverKey === track.key}
												<Loader2 class="w-3.5 h-3.5 animate-spin text-emerald-400" />
												<span>Saving...</span>
											{:else}
												<Upload class="w-3.5 h-3.5 text-emerald-400" />
												<span>Upload</span>
											{/if}
											<input
												type="file"
												accept="image/jpeg,image/png,image/webp"
												onchange={(e) => {
													const f = e.currentTarget.files?.[0];
													if (f) {
														pendingCoverTargetKey = track.key;
														pendingCoverFile = f;
														e.currentTarget.value = '';
													}
												}}
												class="hidden"
											/>
										</label>
										<YouTubeCoverPicker
											disabled={uploadingCoverKey === track.key}
											onFetched={(file) => {
												pendingCoverTargetKey = track.key;
												pendingCoverFile = file;
											}}
										/>
									</div>
								</div>
							</div>
						{/if}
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
					<span>Apply Selected ({assignedReadyCount})</span>
				{/if}
			</button>
		</div>
	</div>
</div>

<CoverCropModal
	file={pendingCoverFile}
	onCancel={() => {
		pendingCoverFile = null;
		pendingCoverTargetKey = null;
	}}
	onConfirm={(croppedFile) => {
		const targetKey = pendingCoverTargetKey;
		pendingCoverFile = null;
		pendingCoverTargetKey = null;
		if (targetKey) {
			uploadCroppedTrackCover(targetKey, croppedFile);
		}
	}}
/>
