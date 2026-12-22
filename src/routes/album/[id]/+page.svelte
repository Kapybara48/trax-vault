<script lang="ts">
	import type { PageData } from './$types.js';
	import type { Track, AudioFormat, QualityRating, CensorshipStatus, LyricsStatus, FixerRules } from '$lib/types/index.js';
	import TrackRow from '$lib/components/TrackRow.svelte';
	import CustomToggle from '$lib/components/CustomToggle.svelte';
	import CustomCheckbox from '$lib/components/CustomCheckbox.svelte';
	import { formatDuration, FORMAT_OPTIONS, QUALITY_OPTIONS, CENSORSHIP_OPTIONS, LYRICS_OPTIONS } from '$lib/utils.js';
	import { parseSearchQuery, matchesTrackFilters } from '$lib/search.js';
	import {
		Disc,
		Disc3,
		Pencil,
		Trash2,
		Plus,
		Layers,
		CheckCircle2,
		AlertTriangle,
		ArrowLeft,
		Music,
		ExternalLink,
		SlidersHorizontal,
		Search,
		X,
		Tag,
		FolderCheck,
		Mic2,
		Save,
		Check,
		FileText,
		Sparkles,
		Upload,
		CheckSquare,
		FolderInput,
		Link2
	} from '@lucide/svelte';
	import LrcLibModal from '$lib/components/LrcLibModal.svelte';
	import BatchLyricsModal from '$lib/components/BatchLyricsModal.svelte';
	import UploadTracksModal from '$lib/components/UploadTracksModal.svelte';
	import MergeAlbumsModal from '$lib/components/MergeAlbumsModal.svelte';
	import CoverCropModal from '$lib/components/CoverCropModal.svelte';
	import YouTubeCoverPicker from '$lib/components/YouTubeCoverPicker.svelte';
	import RelocateFolderModal from '$lib/components/RelocateFolderModal.svelte';
	import CustomSelect from '$lib/components/CustomSelect.svelte';
	import type { LrcLibCandidate } from '$lib/types/index.js';
	import { goto, invalidateAll } from '$app/navigation';
	import { confirmAction, alertAction } from '$lib/services/dialog.svelte.js';

	let { data }: { data: PageData } = $props();

	const isAdmin = $derived(
		Boolean(data.permissions?.view_vault || (data.user && data.user.role === 'admin') || data.authDisabled)
	);

	// Track Select Mode & Bulk Delete State
	let selectMode = $state(false);
	let selectedTrackIds = $state<Set<number>>(new Set());
	let lastSelectedTrackId = $state<number | null>(null);
	let showBulkDeleteModal = $state(false);

	// Relocate / Move Storage State
	let showRelocateModal = $state(false);
	let relocateInitialMode = $state<'move' | 'relink'>('move');
	let relocateSubsetIds = $state<number[]>([]);
	let isAutoFindingMoved = $state(false);
	let relocateNotice = $state<string | null>(null);

	function openRelocateModal(initialMode: 'move' | 'relink', subsetIds: number[] = []) {
		relocateInitialMode = initialMode;
		relocateSubsetIds = subsetIds;
		showRelocateModal = true;
	}

	async function handleQuickAutoFindMoved() {
		if (isAutoFindingMoved) return;
		isAutoFindingMoved = true;
		relocateNotice = null;
		try {
			const res = await fetch(`/api/albums/${album.id}/relocate`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ mode: 'auto_find' })
			});
			const json = await res.json();
			if (!res.ok || json.error) {
				relocateNotice = json.error || 'Could not auto-locate files. Use "Point to New Folder" instead.';
				return;
			}
			relocateNotice = `Relinked ${json.relinkedCount} ${json.relinkedCount === 1 ? 'track' : 'tracks'}${json.detectedFolder ? ` in /music/${json.detectedFolder}` : ''}.`;
			await invalidateAll();
		} catch (err: any) {
			relocateNotice = err?.message || 'Error searching for moved files';
		} finally {
			isAutoFindingMoved = false;
		}
	}
	let bulkDeleteFromDisk = $state(false);
	let isBulkDeleting = $state(false);
	let bulkDeleteProgress = $state<{ done: number; total: number }>({ done: 0, total: 0 });

	function toggleSelectMode() {
		selectMode = !selectMode;
		if (!selectMode) {
			selectedTrackIds = new Set();
			lastSelectedTrackId = null;
		}
	}

	function handleToggleTrackSelect(track: Track, shiftKey: boolean) {
		const next = new Set(selectedTrackIds);
		if (shiftKey && lastSelectedTrackId !== null) {
			const idxA = displayedTracks.findIndex((t) => t.id === lastSelectedTrackId);
			const idxB = displayedTracks.findIndex((t) => t.id === track.id);
			if (idxA !== -1 && idxB !== -1) {
				const [start, end] = idxA < idxB ? [idxA, idxB] : [idxB, idxA];
				const shouldSelect = !next.has(track.id);
				for (let i = start; i <= end; i++) {
					if (shouldSelect) next.add(displayedTracks[i].id);
					else next.delete(displayedTracks[i].id);
				}
				selectedTrackIds = next;
				lastSelectedTrackId = track.id;
				return;
			}
		}
		if (next.has(track.id)) {
			next.delete(track.id);
		} else {
			next.add(track.id);
		}
		selectedTrackIds = next;
		lastSelectedTrackId = track.id;
	}

	function toggleSelectAllDisplayed() {
		if (allDisplayedSelected) {
			const next = new Set(selectedTrackIds);
			for (const t of displayedTracks) next.delete(t.id);
			selectedTrackIds = next;
		} else {
			const next = new Set(selectedTrackIds);
			for (const t of displayedTracks) next.add(t.id);
			selectedTrackIds = next;
		}
	}

	async function handleConfirmBulkDelete() {
		const ids = Array.from(selectedTrackIds);
		if (ids.length === 0 || isBulkDeleting) return;

		isBulkDeleting = true;
		bulkDeleteProgress = { done: 0, total: ids.length };
		const deletedIds = new Set<number>();
		const failures: string[] = [];

		for (const id of ids) {
			try {
				const res = await fetch(`/api/tracks/${id}?deleteFile=${bulkDeleteFromDisk}`, {
					method: 'DELETE'
				});
				if (res.ok) {
					deletedIds.add(id);
				} else {
					const errJson = await res.json().catch(() => ({}));
					failures.push(errJson.error || `Track #${id}`);
				}
			} catch (err: any) {
				failures.push(err?.message || `Track #${id}`);
			}
			bulkDeleteProgress = { done: bulkDeleteProgress.done + 1, total: ids.length };
		}

		if (deletedIds.size > 0) {
			tracks = tracks.filter((t) => !deletedIds.has(t.id));
		}

		isBulkDeleting = false;
		showBulkDeleteModal = false;
		bulkDeleteFromDisk = false;
		selectedTrackIds = new Set();
		lastSelectedTrackId = null;
		selectMode = false;

		if (failures.length > 0) {
			await alertAction(
				`Deleted ${deletedIds.size} of ${ids.length} track(s). Failed (${failures.length}): ${failures.slice(0, 3).join(', ')}`,
				'Partial Delete'
			);
		}
	}

	let tracks = $state<Track[]>([...data.tracks]);
	let album = $state({ ...data.album });

	let showUploadModal = $state(false);
	let showBatchLyricsModal = $state(false);
	let showMergeModal = $state(false);

	// Keep state updated if data changes
	$effect(() => {
		tracks = [...data.tracks];
		album = { ...data.album };
	});

	// Modals and dialogs
	let showEditAlbumModal = $state(false);
	let editAlbumTab = $state<'album' | 'add_track'>('album');
	let filterIssuesOnly = $state(false);
	let trackSearch = $state('');

	// Edit album form state
	let editTitle = $state(album.title);
	let editArtist = $state(album.artist);
	let editYear = $state(album.release_year ? `${album.release_year}` : '');
	let editGenre = $state(album.genre || '');
	let editCoverUrl = $state(album.cover_url || '');
	let editMediaType = $state(album.media_type || 'Digital');
	let editNotes = $state(album.notes || '');

	// Add track form state
	let newTrackTitle = $state('');
	let newTrackNumber = $state<number>(tracks.length + 1);
	let newTrackDisc = $state<number>(1);
	let newTrackArtist = $state('');
	let newTrackDuration = $state('');
	let newTrackFormat = $state<AudioFormat>('FLAC');
	let newTrackQuality = $state<QualityRating>('good');
	let newTrackCensorship = $state<CensorshipStatus>('clean_original');
	let newTrackLyrics = $state<LyricsStatus>('missing');

	// Calculations
	const totalDurationMs = $derived(
		tracks.reduce((acc, t) => acc + (t.duration_ms || 0), 0)
	);

	const badQualityCount = $derived(
		tracks.filter(t => t.quality_rating === 'bad' || t.quality_rating === 'needs_upgrade').length
	);

	const censoredCount = $derived(
		tracks.filter(t => t.censorship === 'censored').length
	);

	const missingLyricsCount = $derived(
		tracks.filter(t => t.lyrics === 'missing').length
	);

	const unsyncedLyricsCount = $derived(
		tracks.filter(t => t.lyrics === 'unsynced_lrc').length
	);

	const missingTracksCount = $derived(
		tracks.filter(t => t.is_missing === 1).length
	);

	const issuesCount = $derived(
		tracks.filter(t => t.needs_attention === 1).length
	);

	const checkedCount = $derived(
		tracks.filter(t => t.manually_checked === 1).length
	);

	const displayedTracks = $derived.by(() => {
		let list = tracks;
		if (filterIssuesOnly) {
			list = list.filter((t) => t.needs_attention === 1);
		}
		if (trackSearch.trim()) {
			const filters = parseSearchQuery(trackSearch);
			list = list.filter((t) => matchesTrackFilters(t, filters));
		}
		return list;
	});

	const selectedTracksList = $derived(tracks.filter((t) => selectedTrackIds.has(t.id)));
	const allDisplayedSelected = $derived(
		displayedTracks.length > 0 && displayedTracks.every((t) => selectedTrackIds.has(t.id))
	);

	// Group tracks by disc number
	const discGroups = $derived.by(() => {
		const groups: { [disc: number]: Track[] } = {};
		for (const tr of displayedTracks) {
			const disc = tr.disc_number || 1;
			if (!groups[disc]) groups[disc] = [];
			groups[disc].push(tr);
		}
		return Object.entries(groups).map(([disc, trs]) => ({
			disc: parseInt(disc, 10),
			tracks: trs.sort((a, b) => a.track_number - b.track_number)
		})).sort((a, b) => a.disc - b.disc);
	});

	function handleTrackUpdated(updated: Track) {
		const idx = tracks.findIndex(t => t.id === updated.id);
		if (idx !== -1) {
			tracks[idx] = updated;
		}
	}

	function handleTrackDeleted(id: number) {
		tracks = tracks.filter(t => t.id !== id);
	}

	function handleUploadSuccess(updatedTracks: Track[]) {
		tracks = [...updatedTracks];
		invalidateAll();
	}

	// Quick Lyrics Modal State
	let selectedLyricsTrack = $state<Track | null>(null);
	let lyricsModalLoading = $state(false);
	let lyricsModalText = $state('');
	let lyricsModalFilePath = $state<string | null>(null);
	let lyricsModalSource = $state<'file' | 'db' | 'none'>('none');
	let lyricsModalStatus = $state<LyricsStatus>('missing');
	let lyricsModalSaving = $state(false);
	let lyricsModalMessage = $state<{ type: 'success' | 'error'; text: string } | null>(null);
	let showAlbumLrcLibModal = $state(false);

	function handleAlbumLrcLibSelect(result: {
		text: string;
		status: LyricsStatus;
		candidate: LrcLibCandidate;
	}) {
		lyricsModalText = result.text;
		lyricsModalStatus = result.status;
		showAlbumLrcLibModal = false;
		lyricsModalMessage = {
			type: 'success',
			text: `Loaded ${result.status === 'synced_lrc' ? 'synced .lrc' : result.status === 'instrumental' ? 'instrumental' : 'plain'} lyrics for "${result.candidate.trackName}" from LRCLIB. Click Save to write to disk!`
		};
	}

	async function openLyricsModal(track: Track) {
		selectedLyricsTrack = track;
		lyricsModalLoading = true;
		lyricsModalText = '';
		lyricsModalFilePath = null;
		lyricsModalMessage = null;
		lyricsModalStatus = track.lyrics;

		try {
			const res = await fetch(`/api/tracks/${track.id}/lyrics`);
			const json = await res.json();
			if (json.success) {
				lyricsModalText = json.lyrics_text || '';
				lyricsModalFilePath = json.companion_path || json.file_path || null;
				lyricsModalSource = json.source;
				lyricsModalStatus = json.status || track.lyrics;
			}
		} catch (err: any) {
			lyricsModalMessage = { type: 'error', text: `Failed to load lyrics: ${err.message}` };
		} finally {
			lyricsModalLoading = false;
		}
	}

	async function saveLyricsModal() {
		if (!selectedLyricsTrack) return;
		lyricsModalSaving = true;
		lyricsModalMessage = null;

		try {
			const res = await fetch(`/api/tracks/${selectedLyricsTrack.id}/lyrics`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					lyrics_text: lyricsModalText,
					status: lyricsModalStatus,
					save_to_disk: true,
					overwrite: true
				})
			});
			const json = await res.json();
			if (json.success) {
				if (json.companion_path) {
					lyricsModalFilePath = json.companion_path;
				}
				lyricsModalSource = json.saved_to_disk ? 'file' : 'db';
				lyricsModalMessage = {
					type: 'success',
					text: json.saved_to_disk
						? 'Saved lyrics to folder companion file and database!'
						: 'Saved lyrics to database.'
				};

				// Update local track state
				const updatedTrack = {
					...selectedLyricsTrack,
					lyrics: lyricsModalStatus,
					lyrics_text: lyricsModalText,
					needs_attention: json.track?.needs_attention ?? selectedLyricsTrack.needs_attention
				};
				handleTrackUpdated(updatedTrack);
			} else {
				lyricsModalMessage = { type: 'error', text: json.error || 'Failed to save lyrics' };
			}
		} catch (err: any) {
			lyricsModalMessage = { type: 'error', text: `Error saving lyrics: ${err.message}` };
		} finally {
			lyricsModalSaving = false;
		}
	}

	async function submitEditAlbum() {
		try {
			const yearNum = editYear.trim() ? parseInt(editYear.trim(), 10) : null;
			const res = await fetch(`/api/albums/${album.id}`, {
				method: 'PATCH',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					title: editTitle,
					artist: editArtist,
					release_year: isNaN(yearNum!) ? null : yearNum,
					genre: editGenre,
					cover_url: editCoverUrl,
					media_type: editMediaType,
					notes: editNotes
				})
			});

			if (res.ok) {
				showEditAlbumModal = false;
				await invalidateAll();
			}
		} catch (err) {
			console.error('Failed to edit album:', err);
		}
	}

	let albumCoverFileInputRef = $state<HTMLInputElement | null>(null);
	let isUploadingAlbumCover = $state(false);
	let pendingCoverFile = $state<File | null>(null);

	async function handleAlbumCoverUpload(file: File) {
		if (!file) return;
		isUploadingAlbumCover = true;
		try {
			const formData = new FormData();
			formData.append('file', file);
			formData.append('albumId', album.id.toString());

			const res = await fetch(`/api/albums/${album.id}/cover`, {
				method: 'POST',
				body: formData
			});
			const json = await res.json();
			if (!res.ok || json.error) {
				alert(json.error || 'Failed to upload cover image');
				return;
			}
			album.cover_url = json.coverUrl;
			editCoverUrl = json.coverUrl;
			await invalidateAll();
		} catch (err: any) {
			console.error('Album cover upload error:', err);
			alert(err.message || 'Error uploading cover');
		} finally {
			isUploadingAlbumCover = false;
		}
	}

	async function submitAddTrack() {
		try {
			// Parse duration mm:ss to ms if provided
			let durationMs: number | null = null;
			if (newTrackDuration.trim()) {
				const parts = newTrackDuration.trim().split(':');
				if (parts.length === 2) {
					const min = parseInt(parts[0], 10);
					const sec = parseInt(parts[1], 10);
					if (!isNaN(min) && !isNaN(sec)) {
						durationMs = (min * 60 + sec) * 1000;
					}
				}
			}

			const res = await fetch(`/api/albums/${album.id}/tracks`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					title: newTrackTitle,
					disc_number: newTrackDisc,
					track_number: newTrackNumber,
					artist: newTrackArtist || null,
					duration_ms: durationMs,
					format: newTrackFormat,
					quality_rating: newTrackQuality,
					censorship: newTrackCensorship,
					lyrics: newTrackLyrics
				})
			});

			if (res.ok) {
				showEditAlbumModal = false;
				newTrackTitle = '';
				newTrackDuration = '';
				newTrackNumber = tracks.length + 2;
				await invalidateAll();
			}
		} catch (err) {
			console.error('Failed to add track:', err);
		}
	}

	async function handleDeleteAlbum() {
		const confirmed = await confirmAction({
			title: 'Unvault Album',
			message: `Remove album "${album.title}" from Vault?\n\nAudio files on disk in your music directory will NOT be deleted, and the album will return to the Library Scanner.`,
			confirmText: 'Unvault Album',
			danger: true
		});
		if (!confirmed) return;

		try {
			const res = await fetch(`/api/albums/${album.id}`, { method: 'DELETE' });
			if (res.ok) {
				goto('/');
			}
		} catch (err) {
			console.error('Failed to delete album:', err);
		}
	}
</script>

<div class="mx-auto max-w-7xl px-4 py-6 sm:px-6">
	<!-- Back Button -->
	<div class="mb-5">
		<a
			href="/"
			class="inline-flex items-center gap-1.5 text-xs font-semibold text-neutral-400 transition hover:text-white"
		>
			<ArrowLeft class="h-4 w-4" />
			Back to Vault
		</a>
	</div>

	<!-- Album Hero Banner -->
	<div class="relative overflow-hidden rounded-3xl border border-neutral-800 bg-gradient-to-b from-neutral-900/90 to-neutral-950 p-6 md:p-8 shadow-2xl">
		<div class="flex flex-col md:flex-row gap-6 md:gap-8 items-center md:items-start">
			<!-- Album Cover Art -->
			<div class="group relative aspect-square w-48 sm:w-56 shrink-0 overflow-hidden rounded-2xl bg-neutral-950 shadow-2xl border border-neutral-800 mx-auto md:mx-0">
				{#if album.cover_url}
					<img
						src={album.cover_url}
						alt={album.title}
						class="h-full w-full object-cover"
						onerror={(e) => {
							(e.currentTarget as HTMLElement).style.display = 'none';
						}}
					/>
				{:else}
					<div class="flex h-full w-full items-center justify-center bg-neutral-900 text-neutral-600">
						<Disc class="h-20 w-20 opacity-30" />
					</div>
				{/if}

				<!-- Overlay on hover to Upload / Replace Cover Image -->
				<div class="absolute inset-0 bg-black/65 opacity-0 group-hover:opacity-100 flex flex-col items-center justify-center transition p-3 text-center pointer-events-none">
					<Upload class="h-8 w-8 text-white mb-1.5 drop-shadow" />
					<span class="text-xs font-bold text-white">Upload New Cover</span>
					<span class="text-[10px] text-neutral-300 mt-0.5">Click or drag image file</span>
				</div>

				<input
					type="file"
					accept="image/jpeg,image/png,image/webp"
					bind:this={albumCoverFileInputRef}
					onchange={(e) => {
						const target = e.currentTarget as HTMLInputElement;
						if (target.files && target.files[0]) {
							pendingCoverFile = target.files[0];
							target.value = '';
						}
					}}
					class="absolute inset-0 opacity-0 cursor-pointer"
					title="Upload cover image"
				/>

				{#if album.media_type}
					<span class="absolute bottom-3 left-3 rounded bg-black/80 px-2 py-0.5 text-xs font-semibold uppercase tracking-wider text-neutral-300 backdrop-blur-sm border border-white/10 pointer-events-none">
						{album.media_type}
					</span>
				{/if}
			</div>

			<!-- Album Metadata & Quick Info -->
			<div class="flex flex-1 flex-col justify-between self-stretch">
				<div>
					<div class="flex flex-wrap items-center gap-2">
						<span class="text-xs font-bold uppercase tracking-widest text-emerald-400">Album</span>
						{#if album.musicbrainz_id}
							<a
								href="https://musicbrainz.org/release/{album.musicbrainz_id}"
								target="_blank"
								rel="noreferrer"
								class="inline-flex items-center gap-1 rounded bg-neutral-800/80 px-2 py-0.5 text-[11px] text-neutral-400 hover:text-emerald-300 border border-neutral-700/60"
								title="View on MusicBrainz"
							>
								<span>MusicBrainz</span>
								<ExternalLink class="h-3 w-3" />
							</a>
						{/if}
					</div>

					<h1 class="mt-2 text-2xl sm:text-4xl font-black tracking-tight text-white">
						{album.title}
					</h1>

					<p class="mt-1 text-lg font-semibold text-neutral-300">
						{album.artist}
					</p>

					<div class="mt-3 flex flex-wrap items-center gap-3 text-xs text-neutral-400">
						{#if album.release_year}
							<span class="font-medium text-neutral-300">{album.release_year}</span>
							<span>•</span>
						{/if}
						<span>{tracks.length} tracks</span>
						{#if totalDurationMs > 0}
							<span>•</span>
							<span>{formatDuration(totalDurationMs)}</span>
						{/if}
						{#if album.genre}
							<span>•</span>
							<span class="rounded bg-neutral-800/60 px-2 py-0.5 text-neutral-300 border border-neutral-700/40">
								{album.genre}
							</span>
						{/if}
					</div>

					{#if album.notes}
						<p class="mt-3 text-xs italic text-neutral-400 bg-neutral-900/50 p-2.5 rounded-xl border border-neutral-800/60">
							"{album.notes}"
						</p>
					{/if}

					{#if data.currentFolderRelative}
						<div class="mt-2.5 inline-flex items-center gap-1.5 rounded-lg bg-neutral-950/70 border border-neutral-800/80 px-2.5 py-1 text-[11px] font-mono text-neutral-400 max-w-full">
							<FolderInput class="h-3.5 w-3.5 text-emerald-400 shrink-0" />
							<span class="truncate">/music/{data.currentFolderRelative}</span>
						</div>
					{/if}
				</div>

				<!-- Issue Badges & Stats Bar -->
				<div class="mt-6 flex flex-wrap items-center gap-2 border-t border-neutral-800/60 pt-4">
					{#if issuesCount === 0}
						<span class="inline-flex items-center gap-1.5 rounded-full bg-emerald-950/80 px-3 py-1 text-xs font-semibold text-emerald-300 border border-emerald-700 whitespace-nowrap">
							<CheckCircle2 class="h-4 w-4" />
							Vault Ready
						</span>
					{:else}
						<span class="inline-flex items-center gap-1.5 rounded-full bg-amber-950/80 px-3 py-1 text-xs font-semibold text-amber-300 border border-amber-600 whitespace-nowrap">
							<AlertTriangle class="h-4 w-4" />
							{issuesCount} Needs Fix
						</span>
					{/if}

					{#if badQualityCount > 0}
						<span class="rounded-lg bg-rose-950/70 px-2.5 py-1 text-xs font-medium text-rose-300 border border-rose-800 whitespace-nowrap">
							{badQualityCount} Bad Quality
						</span>
					{/if}

					{#if censoredCount > 0}
						<span class="rounded-lg bg-rose-950/70 px-2.5 py-1 text-xs font-medium text-rose-300 border border-rose-800 whitespace-nowrap">
							{censoredCount} Censored
						</span>
					{/if}

					{#if missingLyricsCount > 0}
						<span class="rounded-lg bg-amber-950/70 px-2.5 py-1 text-xs font-medium text-amber-300 border border-amber-800 whitespace-nowrap">
							{missingLyricsCount} No Lyrics
						</span>
					{/if}

					{#if unsyncedLyricsCount > 0}
						<span class="rounded-lg bg-amber-950/70 px-2.5 py-1 text-xs font-medium text-amber-300 border border-amber-800 whitespace-nowrap">
							{unsyncedLyricsCount} Unsynced LRC
						</span>
					{/if}

					{#if missingTracksCount > 0}
						<span class="inline-flex items-center gap-1.5 rounded-lg bg-rose-950/80 px-2.5 py-1 text-xs font-bold text-rose-300 border border-rose-700 whitespace-nowrap shadow-sm">
							<AlertTriangle class="h-3.5 w-3.5 text-rose-400" />
							{missingTracksCount} Missing {missingTracksCount === 1 ? 'Song' : 'Songs'}
						</span>
					{/if}
				</div>
			</div>
		</div>

		<!-- Action Bar at Bottom of Hero -->
		<div class="mt-6 flex flex-wrap items-center justify-between gap-3 border-t border-neutral-800/80 pt-4">
			<div class="flex flex-wrap items-center gap-2">
				{#if isAdmin}
					<button
						type="button"
						onclick={() => (showUploadModal = true)}
						class="flex items-center gap-1.5 rounded-xl bg-gradient-to-r from-emerald-600 to-teal-600 hover:from-emerald-500 hover:to-teal-500 px-3.5 py-2 text-xs font-bold text-white shadow shadow-emerald-950/40 transition cursor-pointer"
						title="Upload audio files directly to this album"
					>
						<Upload class="h-4 w-4" />
						Upload Tracks
					</button>
				{/if}

				<button
					type="button"
					onclick={() => {
						showEditAlbumModal = true;
						editAlbumTab = 'album';
					}}
					class="flex items-center gap-1.5 rounded-xl bg-neutral-800 hover:bg-neutral-700 px-3.5 py-2 text-xs font-semibold text-neutral-200 border border-neutral-700 transition cursor-pointer"
					title="Edit album details and add tracks"
				>
					<Pencil class="h-3.5 w-3.5 text-emerald-400" />
					<span>Edit Album &amp; Tracks</span>
				</button>

				<a
					href={`/tagger?albumId=${album.id}`}
					class="flex items-center gap-1.5 rounded-xl bg-neutral-800 hover:bg-neutral-700 hover:text-white px-3.5 py-2 text-xs font-semibold text-neutral-300 border border-neutral-700 transition"
					title="Auto-tag album and download cover artwork with MusicBrainz"
				>
					<Sparkles class="h-3.5 w-3.5 text-emerald-400" />
					<span>Auto-Tag with MusicBrainz</span>
				</a>

				<button
					type="button"
					onclick={() => (showMergeModal = true)}
					class="flex items-center gap-1.5 rounded-xl bg-purple-950/40 hover:bg-purple-900/60 text-purple-300 border border-purple-700/60 hover:border-purple-500 px-3.5 py-2 text-xs font-semibold transition cursor-pointer"
					title="Merge another album into this one (combine split albums, add missing songs, or upgrade quality)"
				>
					<Layers class="h-3.5 w-3.5 text-purple-400" />
					<span>Merge Album</span>
				</button>

				<button
					type="button"
					onclick={() => (showBatchLyricsModal = true)}
					class="flex items-center gap-1.5 rounded-xl bg-teal-600/20 hover:bg-teal-600/30 text-teal-300 border border-teal-500/30 px-3.5 py-2 text-xs font-semibold transition cursor-pointer"
					title="Batch download missing synced lyrics from LRCLIB for this album"
				>
					<Mic2 class="h-3.5 w-3.5 text-teal-400" />
					<span>Download Lyrics</span>
				</button>

				{#if isAdmin}
					<button
						type="button"
						onclick={() => openRelocateModal(data.missingFileCount > 0 ? 'relink' : 'move')}
						class="flex items-center gap-1.5 rounded-xl bg-neutral-800 hover:bg-neutral-700 text-neutral-200 border border-neutral-700 px-3.5 py-2 text-xs font-semibold transition cursor-pointer"
						title="Move files to another folder or point Trax Vault to a moved folder"
					>
						<FolderInput class="h-3.5 w-3.5 text-emerald-400" />
						<span>Move / Relocate</span>
					</button>
				{/if}
			</div>

			<div class="flex items-center gap-3">
				<!-- Issues Only Custom Toggle Switch -->
				<div class="flex items-center gap-2 rounded-xl border border-neutral-800 bg-neutral-900/60 px-3 py-1.5 shadow-sm">
					<AlertTriangle class="h-3.5 w-3.5 {filterIssuesOnly ? 'text-amber-400' : 'text-neutral-500'}" />
					<CustomToggle
						checked={filterIssuesOnly}
						label="Issues Only"
						onchange={(val) => (filterIssuesOnly = val)}
					/>
				</div>

				<button
					type="button"
					onclick={handleDeleteAlbum}
					class="rounded-xl p-2 text-neutral-500 hover:bg-rose-950/60 hover:text-rose-400 transition border border-transparent hover:border-rose-900"
					title="Delete entire album"
				>
					<Trash2 class="h-4 w-4" />
				</button>
			</div>
		</div>
	</div>

	<!-- Missing Tracks Alert Banner -->
	{#if missingTracksCount > 0}
		<div class="mt-5 flex flex-col sm:flex-row sm:items-center justify-between gap-3 rounded-2xl border border-rose-800/60 bg-rose-950/30 p-4 text-xs text-rose-200 shadow-md">
			<div class="flex items-center gap-3">
				<div class="p-2 rounded-xl bg-rose-500/20 border border-rose-500/30 text-rose-400 shrink-0">
					<AlertTriangle class="h-5 w-5" />
				</div>
				<div>
					<p class="font-bold text-rose-100 text-sm">
						{missingTracksCount} {missingTracksCount === 1 ? 'song is' : 'songs are'} missing from this album release
					</p>
					<p class="text-neutral-400 mt-0.5">
						Missing release songs are highlighted in red below. Copy the missing audio files to this album's folder on disk, and the Library Scanner will auto-link them.
					</p>
				</div>
			</div>
			<a
				href={`/tagger?albumId=${album.id}`}
				class="shrink-0 inline-flex items-center gap-1.5 rounded-xl bg-rose-900/60 hover:bg-rose-800/80 text-rose-200 border border-rose-700/60 px-3.5 py-2 font-semibold text-xs transition"
			>
				<Sparkles class="h-3.5 w-3.5 text-rose-300" />
				<span>Review in Tagger</span>
			</a>
		</div>
	{/if}

	<!-- Tracklist Section -->
	<section class="mt-8">
		<!-- Tracklist Header & Search -->
		<div class="mb-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3 rounded-2xl border border-neutral-800 bg-neutral-900/40 p-3.5">
			<div class="flex items-center gap-2">
				<Music class="h-4 w-4 text-emerald-400" />
				<h2 class="text-sm font-bold text-neutral-100">
					Tracklist ({displayedTracks.length})
				</h2>
			</div>

			<div class="flex items-center gap-2.5">
				<!-- Track Search / Filter in Album -->
				<div class="relative w-full sm:w-64">
					<Search class="absolute left-2.5 top-1/2 -translate-y-1/2 h-3.5 w-3.5 text-neutral-500" />
					<input
						type="text"
						bind:value={trackSearch}
						placeholder="Filter tracks..."
						class="w-full rounded-xl border border-neutral-700 bg-neutral-950 pl-8 pr-2.5 py-1 text-xs text-neutral-200 placeholder-neutral-500 focus:outline-none focus:border-emerald-500"
					/>
				</div>

				{#if isAdmin && tracks.length > 0}
					<button
						type="button"
						onclick={toggleSelectMode}
						class="flex items-center gap-1.5 rounded-xl px-3 py-1 text-xs font-semibold border transition cursor-pointer shrink-0 {selectMode
							? 'bg-emerald-600 text-white border-emerald-500 shadow-sm'
							: 'bg-neutral-800 hover:bg-neutral-700 text-neutral-200 border-neutral-700'}"
						title="Select multiple tracks to trash"
					>
						<CheckSquare class="h-3.5 w-3.5 {selectMode ? 'text-white' : 'text-emerald-400'}" />
						<span>{selectMode ? 'Done' : 'Select'}</span>
					</button>
				{/if}

				<button
					type="button"
					onclick={() => {
						showEditAlbumModal = true;
						editAlbumTab = 'add_track';
					}}
					class="flex items-center gap-1 rounded-xl bg-neutral-800 hover:bg-neutral-700 px-3 py-1 text-xs font-semibold text-neutral-200 border border-neutral-700 transition cursor-pointer shrink-0"
					title="Add a new track to this album"
				>
					<Plus class="h-3.5 w-3.5 text-emerald-400" />
					<span>Add Track</span>
				</button>
			</div>
		</div>

		<!-- Bulk Selection Action Bar -->
		{#if isAdmin && (data.missingFileCount > 0 || relocateNotice)}
			<div class="mb-4 rounded-2xl border {data.missingFileCount > 0 ? 'border-amber-500/50 bg-amber-950/30' : 'border-emerald-500/40 bg-emerald-950/25'} px-4 py-3 flex flex-wrap items-center justify-between gap-3 text-xs">
				<div class="flex items-start gap-2.5 min-w-0">
					<AlertTriangle class="h-4 w-4 {data.missingFileCount > 0 ? 'text-amber-400' : 'text-emerald-400'} shrink-0 mt-0.5" />
					<div class="min-w-0">
						{#if data.missingFileCount > 0}
							<div class="font-bold text-amber-200">
								{data.missingFileCount} {data.missingFileCount === 1 ? 'track was' : 'tracks were'} not found at the saved folder path
							</div>
							<div class="text-[11px] text-amber-300/80 mt-0.5">
								Did you move or rename this folder? Auto-find it or point Trax Vault to the new location without losing playlists, likes, or play counts.
							</div>
						{/if}
						{#if relocateNotice}
							<div class="text-[11px] font-medium text-emerald-300 mt-1">{relocateNotice}</div>
						{/if}
					</div>
				</div>
				{#if data.missingFileCount > 0}
					<div class="flex items-center gap-2 shrink-0">
						<button
							type="button"
							disabled={isAutoFindingMoved}
							onclick={handleQuickAutoFindMoved}
							class="inline-flex items-center gap-1.5 rounded-xl bg-amber-500 hover:bg-amber-400 text-neutral-950 font-bold px-3 py-1.5 transition cursor-pointer disabled:opacity-50"
						>
							<Sparkles class="h-3.5 w-3.5" />
							<span>{isAutoFindingMoved ? 'Searching...' : 'Auto-Find Files'}</span>
						</button>
						<button
							type="button"
							onclick={() => openRelocateModal('relink')}
							class="inline-flex items-center gap-1.5 rounded-xl bg-neutral-900 hover:bg-neutral-800 border border-amber-500/40 text-amber-200 font-semibold px-3 py-1.5 transition cursor-pointer"
						>
							<Link2 class="h-3.5 w-3.5" />
							<span>Point to New Folder</span>
						</button>
					</div>
				{/if}
			</div>
		{/if}

		{#if selectMode}
			<div class="mb-3 flex flex-wrap items-center justify-between gap-2.5 rounded-2xl border border-emerald-500/40 bg-emerald-950/30 px-4 py-2.5 text-xs">
				<div class="flex items-center gap-3">
					<button
						type="button"
						onclick={toggleSelectAllDisplayed}
						class="inline-flex items-center gap-1.5 rounded-lg bg-neutral-900 hover:bg-neutral-800 border border-neutral-700 px-2.5 py-1 font-semibold text-neutral-200 transition cursor-pointer"
					>
						<CheckSquare class="h-3.5 w-3.5 text-emerald-400" />
						<span>{allDisplayedSelected ? 'Deselect All' : `Select All (${displayedTracks.length})`}</span>
					</button>
					<span class="font-semibold text-emerald-300">
						{selectedTrackIds.size} selected
					</span>
					<span class="hidden sm:inline text-[11px] text-neutral-400">
						Tip: Shift+Click to select a range
					</span>
				</div>

				<div class="flex items-center gap-2">
					<button
						type="button"
						disabled={selectedTrackIds.size === 0}
						onclick={() => openRelocateModal('move', Array.from(selectedTrackIds))}
						class="inline-flex items-center gap-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-500 disabled:opacity-40 disabled:pointer-events-none px-3 py-1.5 font-semibold text-white shadow-sm transition cursor-pointer"
					>
						<FolderInput class="h-3.5 w-3.5" />
						<span>Move Selected ({selectedTrackIds.size})</span>
					</button>
					<button
						type="button"
						disabled={selectedTrackIds.size === 0}
						onclick={() => {
							bulkDeleteFromDisk = false;
							showBulkDeleteModal = true;
						}}
						class="inline-flex items-center gap-1.5 rounded-xl bg-rose-600 hover:bg-rose-500 disabled:opacity-40 disabled:pointer-events-none px-3 py-1.5 font-semibold text-white shadow-sm transition cursor-pointer"
					>
						<Trash2 class="h-3.5 w-3.5" />
						<span>Trash Selected ({selectedTrackIds.size})</span>
					</button>
					<button
						type="button"
						onclick={toggleSelectMode}
						class="rounded-xl bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 px-2.5 py-1.5 font-medium text-neutral-300 hover:text-white transition cursor-pointer"
					>
						Cancel
					</button>
				</div>
			</div>
		{/if}

		{#if displayedTracks.length > 0}
			<div class="overflow-hidden rounded-2xl border border-neutral-800 bg-neutral-900/30">
				{#each discGroups as group (group.disc)}
					{#if discGroups.length > 1}
						<div class="border-b border-neutral-800 bg-neutral-900/80 px-4 py-2 text-xs font-bold uppercase tracking-wider text-emerald-400 flex items-center gap-2">
							<Disc3 class="h-3.5 w-3.5" />
							Disc {group.disc}
						</div>
					{/if}

					<div class="divide-y divide-neutral-800/40">
						{#each group.tracks as track (track.id)}
							<TrackRow
								{track}
								{isAdmin}
								{selectMode}
								selected={selectedTrackIds.has(track.id)}
								onToggleSelect={handleToggleTrackSelect}
								onTrackUpdated={handleTrackUpdated}
								onTrackDeleted={handleTrackDeleted}
								onOpenLyrics={openLyricsModal}
							/>
						{/each}
					</div>
				{/each}
			</div>
		{:else}
			<div class="rounded-2xl border border-dashed border-neutral-800 p-8 text-center text-neutral-400">
				{#if filterIssuesOnly}
					<CheckCircle2 class="mx-auto h-8 w-8 text-emerald-400 mb-2" />
					<p class="font-semibold text-neutral-200">No issues found!</p>
					<p class="text-xs text-neutral-500 mt-1">All tracks on this album meet your quality, censorship, and lyrics requirements.</p>
				{:else}
					<p>No tracks in this album yet.</p>
					<div class="mt-3 flex items-center justify-center gap-2">
						{#if isAdmin}
							<button
								type="button"
								onclick={() => (showUploadModal = true)}
								class="inline-flex items-center gap-1.5 rounded-xl bg-gradient-to-r from-emerald-600 to-teal-600 px-4 py-2 text-xs font-bold text-white hover:from-emerald-500 hover:to-teal-500 transition shadow-md shadow-emerald-900/30"
							>
								<Upload class="h-4 w-4" /> Upload Tracks
							</button>
						{/if}
						<button
							type="button"
							onclick={() => {
								showEditAlbumModal = true;
								editAlbumTab = 'add_track';
							}}
							class="inline-flex items-center gap-1 rounded-xl bg-neutral-800 px-4 py-2 text-xs font-semibold text-neutral-200 hover:bg-neutral-700 transition border border-neutral-700 cursor-pointer"
						>
							<Plus class="h-4 w-4" /> Add Track
						</button>
					</div>
				{/if}
			</div>
		{/if}
	</section>
</div>

<!-- Modal: Edit Album & Add Track (Unified Modal) -->
{#if showEditAlbumModal}
	<div class="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-sm">
		<div class="w-full max-w-lg rounded-3xl border border-neutral-800 bg-neutral-900 p-6 shadow-2xl max-h-[90vh] overflow-y-auto">
			<!-- Header & Tabs -->
			<div class="flex items-center justify-between border-b border-neutral-800 pb-3">
				<div class="flex items-center gap-1.5 p-1 rounded-xl bg-neutral-950 border border-neutral-800">
					<button
						type="button"
						onclick={() => (editAlbumTab = 'album')}
						class="flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold transition cursor-pointer {editAlbumTab === 'album'
							? 'bg-emerald-600 text-white shadow-sm'
							: 'text-neutral-400 hover:text-white'}"
					>
						<Pencil class="h-3.5 w-3.5" />
						<span>Edit Album</span>
					</button>
					<button
						type="button"
						onclick={() => (editAlbumTab = 'add_track')}
						class="flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold transition cursor-pointer {editAlbumTab === 'add_track'
							? 'bg-emerald-600 text-white shadow-sm'
							: 'text-neutral-400 hover:text-white'}"
					>
						<Plus class="h-3.5 w-3.5" />
						<span>Add Track</span>
					</button>
				</div>
				<button
					type="button"
					onclick={() => (showEditAlbumModal = false)}
					class="text-neutral-400 hover:text-white p-1 cursor-pointer"
				>
					<X class="h-5 w-5" />
				</button>
			</div>

			{#if editAlbumTab === 'album'}
				<!-- TAB 1: Edit Album Metadata -->
				<div class="mt-4 space-y-4">
					<div>
						<label class="block text-xs font-semibold text-neutral-300 mb-1">Album Title *</label>
						<input
							type="text"
							bind:value={editTitle}
							class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
						/>
					</div>

					<div>
						<label class="block text-xs font-semibold text-neutral-300 mb-1">Artist *</label>
						<input
							type="text"
							bind:value={editArtist}
							class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
						/>
					</div>

					<div class="grid grid-cols-2 gap-3">
						<div>
							<label class="block text-xs font-semibold text-neutral-300 mb-1">Release Year</label>
							<input
								type="number"
								bind:value={editYear}
								placeholder="e.g. 1994"
								class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
							/>
						</div>

						<div>
							<label class="block text-xs font-semibold text-neutral-300 mb-1">Media Type</label>
							<CustomSelect
								size="md"
								bind:value={editMediaType}
								class="w-full"
								options={[
									{ value: 'Digital', label: 'Digital / Web' },
									{ value: 'CD', label: 'CD' },
									{ value: 'Vinyl', label: 'Vinyl' },
									{ value: 'Cassette', label: 'Cassette' }
								]}
							/>
						</div>
					</div>

					<div>
						<label class="block text-xs font-semibold text-neutral-300 mb-1">Genre</label>
						<input
							type="text"
							bind:value={editGenre}
							placeholder="e.g. Electronic, Synthpop, Rock"
							class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
						/>
					</div>

					<div>
						<label class="block text-xs font-semibold text-neutral-300 mb-1">Cover Image</label>
						<div class="flex flex-wrap items-center gap-2">
							<input
								type="text"
								bind:value={editCoverUrl}
								placeholder="https://... or upload file"
								class="flex-1 min-w-[180px] rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
							/>
							<label class="flex items-center gap-1.5 px-3 py-2 rounded-xl bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 text-xs font-semibold text-neutral-200 cursor-pointer transition shrink-0">
								<Upload class="h-3.5 w-3.5 text-emerald-400" />
								<span>Upload</span>
								<input
									type="file"
									accept="image/jpeg,image/png,image/webp"
									onchange={(e) => {
										const target = e.currentTarget as HTMLInputElement;
										if (target.files && target.files[0]) {
											pendingCoverFile = target.files[0];
											target.value = '';
										}
									}}
									class="hidden"
								/>
							</label>
							<YouTubeCoverPicker onFetched={(file) => (pendingCoverFile = file)} />
						</div>
					</div>

					<div>
						<label class="block text-xs font-semibold text-neutral-300 mb-1">Album Notes</label>
						<textarea
							bind:value={editNotes}
							rows="2"
							placeholder="Notes about release, origin, or rip details..."
							class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
						></textarea>
					</div>

					<div class="mt-6 flex justify-end gap-3 border-t border-neutral-800 pt-4">
						<button
							type="button"
							onclick={() => (showEditAlbumModal = false)}
							class="rounded-xl bg-neutral-800 px-4 py-2 text-xs font-semibold text-neutral-300 hover:bg-neutral-700 cursor-pointer"
						>
							Cancel
						</button>
						<button
							type="button"
							onclick={submitEditAlbum}
							class="rounded-xl bg-emerald-600 px-5 py-2 text-xs font-bold text-white hover:bg-emerald-500 shadow-md shadow-emerald-600/30 transition cursor-pointer"
						>
							Save Changes
						</button>
					</div>
				</div>
			{:else}
				<!-- TAB 2: Add Track to Album -->
				<div class="mt-4 space-y-4">
					<div>
						<label class="block text-xs font-semibold text-neutral-300 mb-1">Track Title *</label>
						<input
							type="text"
							bind:value={newTrackTitle}
							placeholder="Track name"
							class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
						/>
					</div>

					<div class="grid grid-cols-2 gap-3">
						<div>
							<label class="block text-xs font-semibold text-neutral-300 mb-1">Track Number</label>
							<input
								type="number"
								bind:value={newTrackNumber}
								class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
							/>
						</div>

						<div>
							<label class="block text-xs font-semibold text-neutral-300 mb-1">Disc Number</label>
							<input
								type="number"
								bind:value={newTrackDisc}
								class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
							/>
						</div>
					</div>

					<div class="grid grid-cols-2 gap-3">
						<div>
							<label class="block text-xs font-semibold text-neutral-300 mb-1">Track Artist (optional)</label>
							<input
								type="text"
								bind:value={newTrackArtist}
								placeholder="Leave blank if same as album"
								class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
							/>
						</div>

						<div>
							<label class="block text-xs font-semibold text-neutral-300 mb-1">Duration (mm:ss)</label>
							<input
								type="text"
								bind:value={newTrackDuration}
								placeholder="3:45"
								class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-sm text-neutral-100 focus:outline-none focus:ring-1 focus:ring-emerald-500"
							/>
						</div>
					</div>

					<div class="grid grid-cols-2 gap-3">
						<div>
							<label class="block text-xs font-semibold text-neutral-300 mb-1">Format</label>
							<CustomSelect size="md" bind:value={newTrackFormat} class="w-full" options={FORMAT_OPTIONS} />
						</div>

						<div>
							<label class="block text-xs font-semibold text-neutral-300 mb-1">Audio Quality</label>
							<CustomSelect size="md" bind:value={newTrackQuality} class="w-full" options={QUALITY_OPTIONS} />
						</div>
					</div>

					<div class="grid grid-cols-2 gap-3">
						<div>
							<label class="block text-xs font-semibold text-neutral-300 mb-1">Censorship</label>
							<CustomSelect size="md" bind:value={newTrackCensorship} class="w-full" options={CENSORSHIP_OPTIONS} />
						</div>

						<div>
							<label class="block text-xs font-semibold text-neutral-300 mb-1">Lyrics</label>
							<CustomSelect size="md" bind:value={newTrackLyrics} class="w-full" options={LYRICS_OPTIONS} />
						</div>
					</div>

					<div class="mt-6 flex justify-end gap-3 border-t border-neutral-800 pt-4">
						<button
							type="button"
							onclick={() => (showEditAlbumModal = false)}
							class="rounded-xl bg-neutral-800 px-4 py-2 text-xs font-semibold text-neutral-300 hover:bg-neutral-700 cursor-pointer"
						>
							Cancel
						</button>
						<button
							type="button"
							onclick={submitAddTrack}
							disabled={!newTrackTitle.trim()}
							class="rounded-xl bg-emerald-600 px-5 py-2 text-xs font-bold text-white hover:bg-emerald-500 disabled:opacity-50 shadow-md shadow-emerald-600/30 transition cursor-pointer"
						>
							Add Track
						</button>
					</div>
				</div>
			{/if}
		</div>
	</div>
{/if}

<!-- Quick Lyrics File Viewer & Editor Modal -->
{#if selectedLyricsTrack}
	<div class="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-sm">
		<div class="w-full max-w-2xl rounded-3xl border border-neutral-800 bg-neutral-900 p-6 shadow-2xl flex flex-col max-h-[90vh]">
			<div class="flex items-center justify-between border-b border-neutral-800 pb-4 shrink-0">
				<div class="flex items-center gap-2.5">
					<div class="p-2 rounded-xl bg-indigo-500/10 text-indigo-400 border border-indigo-500/20">
						<FileText class="h-5 w-5" />
					</div>
					<div>
						<h3 class="text-base font-bold text-white flex items-center gap-2">
							Lyrics File Editor
							<span class="text-[11px] font-mono px-2 py-0.5 rounded bg-neutral-800 text-neutral-300 border border-neutral-700">
								Track {selectedLyricsTrack.track_number}
							</span>
						</h3>
						<p class="text-xs text-neutral-400 mt-0.5">
							{selectedLyricsTrack.title} &bull; {selectedLyricsTrack.artist || album.artist}
						</p>
					</div>
				</div>
				<button
					type="button"
					onclick={() => (selectedLyricsTrack = null)}
					class="text-neutral-400 hover:text-white transition p-1"
				>
					<X class="h-5 w-5" />
				</button>
			</div>

			<!-- Companion Folder File Indicator -->
			<div class="mt-4 p-3 rounded-xl bg-neutral-950 border border-neutral-800 flex items-center justify-between gap-3 text-xs shrink-0">
				<div class="flex items-center gap-2 min-w-0">
					<FolderCheck class="h-4 w-4 {lyricsModalFilePath ? 'text-emerald-400' : 'text-neutral-500'} shrink-0" />
					<span class="text-neutral-400 shrink-0">Song Folder File:</span>
					{#if lyricsModalFilePath}
						<code class="px-2 py-0.5 rounded bg-neutral-900 border border-neutral-800 text-emerald-300 font-mono text-[11px] truncate max-w-md" title={lyricsModalFilePath}>
							{lyricsModalFilePath}
						</code>
					{:else}
						<span class="text-neutral-500 italic text-[11px]">
							No companion file yet (will create .lrc in track folder on save)
						</span>
					{/if}
				</div>

				<a
					href="/lrc-maker?trackId={selectedLyricsTrack.id}"
					class="flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-emerald-600/20 border border-emerald-500/30 text-emerald-300 hover:bg-emerald-600/30 text-xs font-medium transition shrink-0"
				>
					<Mic2 class="h-3 w-3" />
					<span>Open LRC Studio</span>
				</a>
			</div>

			<!-- Status Banner -->
			{#if lyricsModalMessage}
				<div class="mt-3 p-2.5 rounded-xl border text-xs flex items-center justify-between shrink-0 {lyricsModalMessage.type === 'success' ? 'bg-emerald-950/40 border-emerald-800/60 text-emerald-300' : 'bg-rose-950/40 border-rose-800/60 text-rose-300'}">
					<div class="flex items-center gap-2">
						{#if lyricsModalMessage.type === 'success'}
							<Check class="h-4 w-4 text-emerald-400 shrink-0" />
						{:else}
							<AlertTriangle class="h-4 w-4 text-rose-400 shrink-0" />
						{/if}
						<span>{lyricsModalMessage.text}</span>
					</div>
					<button type="button" onclick={() => (lyricsModalMessage = null)} class="text-neutral-400 hover:text-white text-xs">✕</button>
				</div>
			{/if}

			<!-- Lyrics Editor Textarea -->
			<div class="mt-4 flex-1 flex flex-col min-h-0">
				<div class="flex items-center justify-between text-xs text-neutral-400 mb-2 shrink-0">
					<span>Lyrics content (plain text or synced [mm:ss.xx] timestamps):</span>
					<div class="flex items-center gap-2">
						<button
							type="button"
							onclick={() => (showAlbumLrcLibModal = true)}
							class="px-2.5 py-0.5 rounded bg-indigo-950/70 border border-indigo-700/70 text-indigo-300 hover:bg-indigo-900/80 text-[11px] font-semibold transition cursor-pointer flex items-center gap-1 shadow-sm"
							title="Search and select lyrics candidates from LRCLIB"
						>
							<Sparkles class="h-3 w-3 text-indigo-400" />
							<span>Fetch LRCLIB</span>
						</button>
						<button
							type="button"
							onclick={() => {
								lyricsModalStatus = 'instrumental';
								lyricsModalText = '[00:00.00]♪';
							}}
							class="px-2 py-0.5 rounded bg-purple-950/60 border border-purple-800/60 text-purple-300 hover:bg-purple-900/60 text-[11px] font-medium transition cursor-pointer flex items-center gap-1"
							title="Mark track as instrumental ([00:00.00]♪)"
						>
							<span class="font-serif">♪</span>
							<span>Mark Instrumental</span>
						</button>
						<button
							type="button"
							onclick={() => {
								lyricsModalStatus = 'censored_lrc';
							}}
							class="px-2 py-0.5 rounded bg-orange-950/60 border border-orange-800/60 text-orange-300 hover:bg-orange-900/60 text-[11px] font-medium transition cursor-pointer flex items-center gap-1"
							title="Mark lyrics as censored .lrc (requires uncensored replacement)"
						>
							<AlertTriangle class="h-3 w-3 text-orange-400" />
							<span>Mark Censored</span>
						</button>
						<span class="text-[11px] text-neutral-500">Lyrics Status:</span>
						<CustomSelect size="xs" bind:value={lyricsModalStatus} options={LYRICS_OPTIONS} />
					</div>
				</div>

				{#if lyricsModalLoading}
					<div class="flex-1 flex items-center justify-center p-8 bg-neutral-950 border border-neutral-800 rounded-xl text-neutral-500 text-xs">
						Loading lyrics from song folder...
					</div>
				{:else}
					<textarea
						bind:value={lyricsModalText}
						placeholder="Paste or write lyrics here..."
						rows="12"
						class="w-full flex-1 bg-neutral-950 border border-neutral-800 rounded-xl p-3.5 font-mono text-xs text-neutral-200 focus:outline-none focus:border-emerald-500 resize-none leading-relaxed"
					></textarea>
				{/if}
			</div>

			<!-- Footer Actions -->
			<div class="mt-4 flex items-center justify-between border-t border-neutral-800 pt-3 shrink-0">
				<span class="text-[11px] text-neutral-500">
					{lyricsModalText.split('\n').filter(l => l.trim()).length} lines &bull; Writes directly to disk & database
				</span>

				<div class="flex items-center gap-2">
					<button
						type="button"
						onclick={() => (selectedLyricsTrack = null)}
						class="rounded-xl bg-neutral-800 px-4 py-2 text-xs font-semibold text-neutral-300 hover:bg-neutral-700 transition"
					>
						Close
					</button>
					<button
						type="button"
						onclick={saveLyricsModal}
						disabled={lyricsModalSaving || lyricsModalLoading}
						class="flex items-center gap-1.5 rounded-xl bg-emerald-600 px-4 py-2 text-xs font-bold text-white hover:bg-emerald-500 transition shadow-md shadow-emerald-600/30 disabled:opacity-50"
					>
						<Save class="h-3.5 w-3.5" />
						<span>{lyricsModalSaving ? 'Saving...' : 'Save to File & Vault'}</span>
					</button>
				</div>
			</div>
		</div>
	</div>
{/if}

{#if selectedLyricsTrack}
	<LrcLibModal
		open={showAlbumLrcLibModal}
		trackTitle={selectedLyricsTrack.title}
		trackArtist={selectedLyricsTrack.artist || album.artist}
		albumTitle={album.title}
		durationSeconds={selectedLyricsTrack.duration_ms ? selectedLyricsTrack.duration_ms / 1000 : 0}
		onSelectLyrics={handleAlbumLrcLibSelect}
		onClose={() => (showAlbumLrcLibModal = false)}
	/>
{/if}

<BatchLyricsModal
	isOpen={showBatchLyricsModal}
	currentAlbumId={album.id}
	currentAlbumTitle={album.title}
	onClose={() => (showBatchLyricsModal = false)}
	onComplete={async () => {
		await invalidateAll();
	}}
/>

<UploadTracksModal
	albumId={album.id}
	albumTitle={album.title}
	isOpen={showUploadModal}
	onClose={() => (showUploadModal = false)}
	onUploadSuccess={handleUploadSuccess}
/>

<MergeAlbumsModal
	bind:isOpen={showMergeModal}
	initialPrimaryAlbum={album}
	allAlbums={data.allAlbums || []}
	onmerged={(newAlbumId) => {
		goto(`/album/${newAlbumId}`, { invalidateAll: true });
	}}
/>

<CoverCropModal
	file={pendingCoverFile}
	onCancel={() => (pendingCoverFile = null)}
	onConfirm={(croppedFile) => {
		pendingCoverFile = null;
		handleAlbumCoverUpload(croppedFile);
	}}
/>

<!-- Modal: Bulk Delete Selected Tracks -->
{#if showBulkDeleteModal}
	<div class="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-sm">
		<div class="w-full max-w-md rounded-2xl border border-neutral-800 bg-neutral-900 p-6 shadow-2xl space-y-5 animate-in fade-in zoom-in-95 duration-150">
			<div class="flex items-start justify-between gap-3 border-b border-neutral-800 pb-4">
				<div class="flex items-center gap-3">
					<div class="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-rose-950/80 border border-rose-700/60 text-rose-400">
						<Trash2 class="h-5 w-5" />
					</div>
					<div>
						<h3 class="text-base font-bold text-white">
							Delete {selectedTracksList.length} Selected {selectedTracksList.length === 1 ? 'Track' : 'Tracks'}
						</h3>
						<p class="text-xs text-neutral-400">
							From <strong class="text-neutral-200">{album.title}</strong>
						</p>
					</div>
				</div>
				<button
					type="button"
					disabled={isBulkDeleting}
					onclick={() => (showBulkDeleteModal = false)}
					class="rounded-lg p-1 text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer disabled:opacity-40"
				>
					<X class="h-5 w-5" />
				</button>
			</div>

			<!-- Preview of selected tracks -->
			<div class="max-h-36 overflow-y-auto rounded-xl border border-neutral-800 bg-neutral-950/70 p-3 space-y-1 text-xs">
				{#each selectedTracksList.slice(0, 8) as t (t.id)}
					<div class="flex items-center gap-2 text-neutral-300 truncate">
						<span class="font-mono text-[11px] text-neutral-500 w-5 text-right shrink-0">{t.track_number}.</span>
						<span class="truncate">{t.title}</span>
					</div>
				{/each}
				{#if selectedTracksList.length > 8}
					<div class="text-[11px] text-neutral-500 pl-7 pt-0.5">
						...and {selectedTracksList.length - 8} more
					</div>
				{/if}
			</div>

			<!-- Delete from disk option -->
			<div
				class="rounded-xl border p-3.5 transition {bulkDeleteFromDisk ? 'border-rose-600/70 bg-rose-950/35' : 'border-neutral-800 bg-neutral-950/60'}"
			>
				<button
					type="button"
					disabled={isBulkDeleting}
					onclick={() => (bulkDeleteFromDisk = !bulkDeleteFromDisk)}
					class="w-full flex items-start gap-3 text-left cursor-pointer disabled:opacity-50"
				>
					<div class="mt-0.5 shrink-0">
						<CustomCheckbox
							checked={bulkDeleteFromDisk}
							disabled={isBulkDeleting}
							onchange={(val) => (bulkDeleteFromDisk = val)}
						/>
					</div>
					<span class="text-xs font-semibold text-neutral-200 leading-snug">
						Also permanently delete audio files &amp; lyrics (.lrc/.txt) from disk
					</span>
				</button>
				{#if bulkDeleteFromDisk}
					<div class="mt-2.5 flex items-start gap-2 rounded-lg bg-rose-950/70 border border-rose-800/60 p-2.5 text-[11px] text-rose-200 leading-relaxed">
						<AlertTriangle class="h-4 w-4 text-rose-400 shrink-0 mt-0.5" />
						<span>
							<strong>Warning:</strong> The actual audio files and companion lyrics files on your server storage will be permanently erased and cannot be recovered.
						</span>
					</div>
				{:else}
					<p class="mt-1.5 text-[11px] text-neutral-500 pl-7">
						Leaves files untouched on disk — only removes these tracks from your Trax Vault database.
					</p>
				{/if}
			</div>

			<!-- Actions -->
			<div class="flex items-center justify-end gap-2.5 pt-2 border-t border-neutral-800">
				<button
					type="button"
					disabled={isBulkDeleting}
					onclick={() => (showBulkDeleteModal = false)}
					class="rounded-xl px-4 py-2 text-xs font-medium text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer disabled:opacity-40"
				>
					Cancel
				</button>
				<button
					type="button"
					disabled={isBulkDeleting}
					onclick={handleConfirmBulkDelete}
					class="inline-flex items-center gap-1.5 rounded-xl px-4 py-2 text-xs font-bold text-white shadow-lg transition cursor-pointer disabled:opacity-60 {bulkDeleteFromDisk
						? 'bg-rose-600 hover:bg-rose-500 shadow-rose-950/60'
						: 'bg-rose-700 hover:bg-rose-600 shadow-rose-950/40'}"
				>
					{#if isBulkDeleting}
						<div class="h-3.5 w-3.5 animate-spin rounded-full border-2 border-white border-t-transparent"></div>
						<span>Deleting {bulkDeleteProgress.done}/{bulkDeleteProgress.total}...</span>
					{:else}
						<Trash2 class="h-3.5 w-3.5" />
						<span>{bulkDeleteFromDisk ? 'Delete from Vault & Disk' : 'Remove from Vault'}</span>
					{/if}
				</button>
			</div>
		</div>
	</div>
{/if}

<RelocateFolderModal
	open={showRelocateModal}
	albumId={album.id}
	albumTitle={album.title}
	currentFolderRelative={data.currentFolderRelative || ''}
	initialMode={relocateInitialMode}
	selectedTrackIds={relocateSubsetIds}
	onClose={() => (showRelocateModal = false)}
	onSuccess={async (msg) => {
		relocateNotice = msg;
		selectMode = false;
		selectedTrackIds = new Set();
		await invalidateAll();
	}}
/>
