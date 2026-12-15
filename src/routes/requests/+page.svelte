<script lang="ts">
	import { invalidateAll } from '$app/navigation';
	import type { PageData } from './$types.js';
	import type { MusicRequest, MusicRequestStatus, MusicRequestType } from '$lib/server/db.js';
	import {
		Inbox,
		Plus,
		Music,
		Disc3,
		Link2,
		ExternalLink,
		CheckCircle2,
		Clock,
		XCircle,
		ThumbsUp,
		Trash2,
		Search,
		Loader2,
		X
	} from '@lucide/svelte';

	let { data }: { data: PageData } = $props();

	let requests = $state<MusicRequest[]>([...data.requests]);
	$effect(() => {
		requests = [...data.requests];
	});

	interface DraftRow {
		id: number;
		title: string;
		artist: string;
		url: string;
		notes: string;
	}

	let nextRowId = 1;
	function createEmptyRow(): DraftRow {
		return { id: nextRowId++, title: '', artist: '', url: '', notes: '' };
	}

	function rowHasContent(r: DraftRow): boolean {
		return Boolean(r.title.trim() || r.artist.trim() || r.url.trim() || r.notes.trim());
	}

	// Separate multi-row forms for Songs and Albums
	let songRows = $state<DraftRow[]>([createEmptyRow()]);
	let albumRows = $state<DraftRow[]>([createEmptyRow()]);

	let submittingSongs = $state(false);
	let songError = $state<string | null>(null);
	let songSuccess = $state<string | null>(null);

	let submittingAlbums = $state(false);
	let albumError = $state<string | null>(null);
	let albumSuccess = $state<string | null>(null);

	function ensureTrailingEmptyRow(type: MusicRequestType) {
		const list = type === 'song' ? songRows : albumRows;
		const last = list[list.length - 1];
		if (!last || rowHasContent(last)) {
			if (type === 'song') songRows = [...songRows, createEmptyRow()];
			else albumRows = [...albumRows, createEmptyRow()];
		}
	}

	function removeDraftRow(type: MusicRequestType, rowId: number) {
		if (type === 'song') {
			const next = songRows.filter((r) => r.id !== rowId);
			songRows = next.length > 0 ? next : [createEmptyRow()];
			ensureTrailingEmptyRow('song');
		} else {
			const next = albumRows.filter((r) => r.id !== rowId);
			albumRows = next.length > 0 ? next : [createEmptyRow()];
			ensureTrailingEmptyRow('album');
		}
	}

	const filledSongRows = $derived(songRows.filter(rowHasContent));
	const filledAlbumRows = $derived(albumRows.filter(rowHasContent));

	// Filtering
	let statusFilter = $state<'all' | MusicRequestStatus>('all');
	let searchQuery = $state('');
	let busyId = $state<number | null>(null);

	const counts = $derived.by(() => {
		let pending = 0;
		let approved = 0;
		let completed = 0;
		let rejected = 0;
		for (const r of requests) {
			if (r.status === 'pending') pending++;
			else if (r.status === 'approved') approved++;
			else if (r.status === 'completed') completed++;
			else if (r.status === 'rejected') rejected++;
		}
		return { all: requests.length, pending, approved, completed, rejected };
	});

	const filteredRequests = $derived.by(() => {
		const q = searchQuery.trim().toLowerCase();
		return requests.filter((r) => {
			if (statusFilter !== 'all' && r.status !== statusFilter) return false;
			if (!q) return true;
			return (
				r.title.toLowerCase().includes(q) ||
				r.artist.toLowerCase().includes(q) ||
				r.username.toLowerCase().includes(q) ||
				(r.url && r.url.toLowerCase().includes(q)) ||
				(r.notes && r.notes.toLowerCase().includes(q))
			);
		});
	});

	function formatRelativeTime(sqliteUtc: string): string {
		if (!sqliteUtc) return '';
		const d = new Date(sqliteUtc.includes('T') ? sqliteUtc : sqliteUtc.replace(' ', 'T') + 'Z');
		if (Number.isNaN(d.getTime())) return sqliteUtc;
		const diffSec = Math.max(0, Math.floor((Date.now() - d.getTime()) / 1000));
		if (diffSec < 60) return 'just now';
		if (diffSec < 3600) return `${Math.floor(diffSec / 60)}m ago`;
		if (diffSec < 86400) return `${Math.floor(diffSec / 3600)}h ago`;
		if (diffSec < 7 * 86400) return `${Math.floor(diffSec / 86400)}d ago`;
		return d.toLocaleDateString();
	}

	async function submitBatch(type: MusicRequestType, e: SubmitEvent) {
		e.preventDefault();
		const rows = type === 'song' ? filledSongRows : filledAlbumRows;
		if (rows.length === 0) return;

		if (type === 'song') {
			if (submittingSongs) return;
			submittingSongs = true;
			songError = null;
			songSuccess = null;
		} else {
			if (submittingAlbums) return;
			submittingAlbums = true;
			albumError = null;
			albumSuccess = null;
		}

		try {
			const res = await fetch('/api/requests', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					items: rows.map((r) => ({
						request_type: type,
						title: r.title.trim(),
						artist: r.artist.trim(),
						url: r.url.trim(),
						notes: r.notes.trim()
					}))
				})
			});
			const resData = await res.json();
			if (!res.ok) {
				if (type === 'song') songError = resData.error || 'Failed to submit song requests';
				else albumError = resData.error || 'Failed to submit album requests';
				return;
			}

			const created: MusicRequest[] = Array.isArray(resData.requests)
				? resData.requests
				: resData.request
					? [resData.request]
					: [];

			requests = [...created.reverse(), ...requests];

			if (type === 'song') {
				songRows = [createEmptyRow()];
				songSuccess = `Submitted ${created.length} song request${created.length === 1 ? '' : 's'}!`;
				setTimeout(() => (songSuccess = null), 3000);
			} else {
				albumRows = [createEmptyRow()];
				albumSuccess = `Submitted ${created.length} album request${created.length === 1 ? '' : 's'}!`;
				setTimeout(() => (albumSuccess = null), 3000);
			}
			await invalidateAll();
		} catch (err: any) {
			if (type === 'song') songError = err?.message || 'Network error';
			else albumError = err?.message || 'Network error';
		} finally {
			if (type === 'song') submittingSongs = false;
			else submittingAlbums = false;
		}
	}

	async function setStatus(id: number, status: MusicRequestStatus) {
		busyId = id;
		try {
			const res = await fetch(`/api/requests/${id}`, {
				method: 'PATCH',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ status })
			});
			const resData = await res.json();
			if (res.ok && resData.request) {
				requests = requests.map((r) => (r.id === id ? resData.request : r));
				await invalidateAll();
			}
		} finally {
			busyId = null;
		}
	}

	async function removeRequest(id: number) {
		busyId = id;
		try {
			const res = await fetch(`/api/requests/${id}`, { method: 'DELETE' });
			if (res.ok) {
				requests = requests.filter((r) => r.id !== id);
				await invalidateAll();
			}
		} finally {
			busyId = null;
		}
	}
</script>

<svelte:head>
	<title>Requests &mdash; Trax Vault</title>
</svelte:head>

<div class="mx-auto max-w-6xl px-4 py-6 sm:px-6 space-y-5">
	<!-- Header -->
	<div class="flex items-center gap-2.5">
		<div class="w-9 h-9 rounded-xl bg-emerald-950/80 border border-emerald-500/40 flex items-center justify-center text-emerald-400">
			<Inbox class="w-5 h-5" />
		</div>
		<div>
			<h1 class="text-xl sm:text-2xl font-black text-white tracking-tight">Music Requests</h1>
			<p class="text-xs text-neutral-400">Fill in at least one field per line — a new row appears automatically</p>
		</div>
	</div>

	<!-- FORM 1: Request Songs -->
	<form
		onsubmit={(e) => submitBatch('song', e)}
		class="rounded-2xl border border-neutral-800 bg-neutral-900/60 p-4 space-y-3 shadow-lg"
	>
		<div class="flex items-center justify-between gap-2">
			<div class="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-sky-300">
				<Music class="w-4 h-4" />
				<span>Request Songs</span>
			</div>
			<button
				type="submit"
				disabled={submittingSongs || filledSongRows.length === 0}
				class="flex items-center gap-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-500 px-4 py-1.5 text-xs font-bold text-white shadow-md shadow-emerald-600/20 transition cursor-pointer disabled:opacity-40"
			>
				{#if submittingSongs}
					<Loader2 class="w-3.5 h-3.5 animate-spin" />
					<span>Submitting...</span>
				{:else}
					<Plus class="w-3.5 h-3.5" />
					<span>Submit {filledSongRows.length > 0 ? `${filledSongRows.length} Song${filledSongRows.length === 1 ? '' : 's'}` : 'Songs'}</span>
				{/if}
			</button>
		</div>

		<div class="space-y-2">
			{#each songRows as row, idx (row.id)}
				<div class="grid grid-cols-1 md:grid-cols-[1.2fr_1fr_1.4fr_1fr_auto] gap-2 items-center">
					<input
						type="text"
						bind:value={row.title}
						oninput={() => ensureTrailingEmptyRow('song')}
						placeholder="Song title"
						class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
					/>
					<input
						type="text"
						bind:value={row.artist}
						oninput={() => ensureTrailingEmptyRow('song')}
						placeholder="Artist"
						class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
					/>
					<div class="relative">
						<Link2 class="w-3.5 h-3.5 absolute left-2.5 top-1/2 -translate-y-1/2 text-neutral-500" />
						<input
							type="url"
							bind:value={row.url}
							oninput={() => ensureTrailingEmptyRow('song')}
							placeholder="Reference URL"
							class="w-full rounded-xl border border-neutral-700 bg-neutral-950 pl-8 pr-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
						/>
					</div>
					<input
						type="text"
						bind:value={row.notes}
						oninput={() => ensureTrailingEmptyRow('song')}
						placeholder="Notes"
						class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
					/>
					<button
						type="button"
						onclick={() => removeDraftRow('song', row.id)}
						disabled={songRows.length === 1 && !rowHasContent(row)}
						class="p-1.5 rounded-lg text-neutral-500 hover:text-rose-400 hover:bg-neutral-800 transition cursor-pointer disabled:opacity-20 justify-self-end"
						title="Remove line"
					>
						<X class="w-3.5 h-3.5" />
					</button>
				</div>
			{/each}
		</div>

		{#if songError}
			<div class="rounded-xl bg-rose-950/60 border border-rose-500/40 px-3 py-2 text-xs text-rose-300">
				{songError}
			</div>
		{/if}
		{#if songSuccess}
			<div class="rounded-xl bg-emerald-950/60 border border-emerald-500/40 px-3 py-2 text-xs text-emerald-300">
				{songSuccess}
			</div>
		{/if}
	</form>

	<!-- FORM 2: Request Albums -->
	<form
		onsubmit={(e) => submitBatch('album', e)}
		class="rounded-2xl border border-neutral-800 bg-neutral-900/60 p-4 space-y-3 shadow-lg"
	>
		<div class="flex items-center justify-between gap-2">
			<div class="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-purple-300">
				<Disc3 class="w-4 h-4" />
				<span>Request Albums</span>
			</div>
			<button
				type="submit"
				disabled={submittingAlbums || filledAlbumRows.length === 0}
				class="flex items-center gap-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-500 px-4 py-1.5 text-xs font-bold text-white shadow-md shadow-emerald-600/20 transition cursor-pointer disabled:opacity-40"
			>
				{#if submittingAlbums}
					<Loader2 class="w-3.5 h-3.5 animate-spin" />
					<span>Submitting...</span>
				{:else}
					<Plus class="w-3.5 h-3.5" />
					<span>Submit {filledAlbumRows.length > 0 ? `${filledAlbumRows.length} Album${filledAlbumRows.length === 1 ? '' : 's'}` : 'Albums'}</span>
				{/if}
			</button>
		</div>

		<div class="space-y-2">
			{#each albumRows as row, idx (row.id)}
				<div class="grid grid-cols-1 md:grid-cols-[1.2fr_1fr_1.4fr_1fr_auto] gap-2 items-center">
					<input
						type="text"
						bind:value={row.title}
						oninput={() => ensureTrailingEmptyRow('album')}
						placeholder="Album title"
						class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
					/>
					<input
						type="text"
						bind:value={row.artist}
						oninput={() => ensureTrailingEmptyRow('album')}
						placeholder="Artist"
						class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
					/>
					<div class="relative">
						<Link2 class="w-3.5 h-3.5 absolute left-2.5 top-1/2 -translate-y-1/2 text-neutral-500" />
						<input
							type="url"
							bind:value={row.url}
							oninput={() => ensureTrailingEmptyRow('album')}
							placeholder="Reference URL"
							class="w-full rounded-xl border border-neutral-700 bg-neutral-950 pl-8 pr-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
						/>
					</div>
					<input
						type="text"
						bind:value={row.notes}
						oninput={() => ensureTrailingEmptyRow('album')}
						placeholder="Notes"
						class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
					/>
					<button
						type="button"
						onclick={() => removeDraftRow('album', row.id)}
						disabled={albumRows.length === 1 && !rowHasContent(row)}
						class="p-1.5 rounded-lg text-neutral-500 hover:text-rose-400 hover:bg-neutral-800 transition cursor-pointer disabled:opacity-20 justify-self-end"
						title="Remove line"
					>
						<X class="w-3.5 h-3.5" />
					</button>
				</div>
			{/each}
		</div>

		{#if albumError}
			<div class="rounded-xl bg-rose-950/60 border border-rose-500/40 px-3 py-2 text-xs text-rose-300">
				{albumError}
			</div>
		{/if}
		{#if albumSuccess}
			<div class="rounded-xl bg-emerald-950/60 border border-emerald-500/40 px-3 py-2 text-xs text-emerald-300">
				{albumSuccess}
			</div>
		{/if}
	</form>

	<!-- Filter & Search Bar -->
	<div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3 pt-1">
		<div class="flex flex-wrap items-center gap-1.5 text-xs">
			{#each [
				{ key: 'all', label: `All (${counts.all})` },
				{ key: 'pending', label: `Pending (${counts.pending})` },
				{ key: 'approved', label: `Approved (${counts.approved})` },
				{ key: 'completed', label: `Completed (${counts.completed})` },
				{ key: 'rejected', label: `Rejected (${counts.rejected})` }
			] as tab}
				<button
					type="button"
					onclick={() => (statusFilter = tab.key as any)}
					class="rounded-xl px-3 py-1.5 font-semibold transition cursor-pointer {statusFilter === tab.key
						? 'bg-emerald-600 text-white'
						: 'bg-neutral-900 border border-neutral-800 text-neutral-400 hover:text-white'}"
				>
					{tab.label}
				</button>
			{/each}
		</div>

		<div class="relative w-full sm:w-64">
			<Search class="w-3.5 h-3.5 absolute left-3 top-1/2 -translate-y-1/2 text-neutral-500" />
			<input
				type="text"
				bind:value={searchQuery}
				placeholder="Search requests..."
				class="w-full rounded-xl border border-neutral-800 bg-neutral-950 pl-8 pr-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
			/>
		</div>
	</div>

	<!-- Requests List -->
	{#if filteredRequests.length === 0}
		<div class="rounded-2xl border border-dashed border-neutral-800 py-14 text-center space-y-1.5">
			<Inbox class="w-9 h-9 text-neutral-600 mx-auto" />
			<p class="text-sm font-semibold text-neutral-300">No requests yet</p>
			<p class="text-xs text-neutral-500">Add songs or albums above to get started.</p>
		</div>
	{:else}
		<div class="space-y-2.5">
			{#each filteredRequests as req (req.id)}
				{@const isOwner = data.currentUserId === req.user_id}
				<div class="rounded-2xl border border-neutral-800 bg-neutral-900/50 p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3 hover:border-neutral-700/80 transition">
					<div class="min-w-0 flex-1 space-y-1.5">
						<div class="flex flex-wrap items-center gap-2">
							<span class="inline-flex items-center gap-1 rounded-md px-2 py-0.5 text-[10px] font-bold uppercase tracking-wider border {req.request_type === 'album'
								? 'bg-purple-950/60 border-purple-500/40 text-purple-300'
								: 'bg-sky-950/60 border-sky-500/40 text-sky-300'}">
								{#if req.request_type === 'album'}
									<Disc3 class="w-3 h-3" />
								{:else}
									<Music class="w-3 h-3" />
								{/if}
								{req.request_type}
							</span>

							{#if req.title}
								<span class="text-sm font-bold text-white truncate">{req.title}</span>
							{:else if req.artist}
								<span class="text-sm font-bold text-white truncate">{req.artist}</span>
							{:else if req.url}
								<span class="text-sm font-bold text-emerald-300 truncate max-w-xs">{req.url}</span>
							{:else if req.notes}
								<span class="text-sm font-bold text-neutral-200 truncate max-w-xs">{req.notes}</span>
							{/if}

							{#if req.title && req.artist}
								<span class="text-xs text-neutral-400 truncate">by <strong class="text-neutral-200 font-semibold">{req.artist}</strong></span>
							{/if}

							<!-- Status Badge -->
							{#if req.status === 'pending'}
								<span class="inline-flex items-center gap-1 rounded-full bg-amber-950/70 border border-amber-500/40 px-2 py-0.5 text-[10px] font-bold text-amber-300">
									<Clock class="w-3 h-3" /> Pending
								</span>
							{:else if req.status === 'approved'}
								<span class="inline-flex items-center gap-1 rounded-full bg-sky-950/70 border border-sky-500/40 px-2 py-0.5 text-[10px] font-bold text-sky-300">
									<ThumbsUp class="w-3 h-3" /> Approved
								</span>
							{:else if req.status === 'completed'}
								<span class="inline-flex items-center gap-1 rounded-full bg-emerald-950/70 border border-emerald-500/40 px-2 py-0.5 text-[10px] font-bold text-emerald-300">
									<CheckCircle2 class="w-3 h-3" /> Completed
								</span>
							{:else}
								<span class="inline-flex items-center gap-1 rounded-full bg-rose-950/70 border border-rose-500/40 px-2 py-0.5 text-[10px] font-bold text-rose-300">
									<XCircle class="w-3 h-3" /> Rejected
								</span>
							{/if}
						</div>

						<div class="flex flex-wrap items-center gap-2 text-[11px] text-neutral-400">
							<span>Requested by <strong class="text-neutral-300">{req.username}</strong></span>
							<span>•</span>
							<span>{formatRelativeTime(req.created_at)}</span>
							{#if req.url}
								<span>•</span>
								<a
									href={req.url}
									target="_blank"
									rel="noopener noreferrer"
									class="inline-flex items-center gap-1 text-emerald-400 hover:text-emerald-300 underline underline-offset-2 truncate max-w-xs"
								>
									<ExternalLink class="w-3 h-3 shrink-0" />
									<span class="truncate">{req.url}</span>
								</a>
							{/if}
						</div>

						{#if req.notes}
							<p class="text-xs text-neutral-400 italic">"{req.notes}"</p>
						{/if}
					</div>

					<!-- Action Buttons -->
					<div class="flex flex-wrap items-center gap-1.5 shrink-0">
						{#if data.isAdmin}
							{#if req.status !== 'approved' && req.status !== 'completed'}
								<button
									type="button"
									disabled={busyId === req.id}
									onclick={() => setStatus(req.id, 'approved')}
									class="rounded-lg bg-neutral-800 hover:bg-sky-900/60 border border-neutral-700 hover:border-sky-500/40 px-2.5 py-1.5 text-[11px] font-semibold text-sky-300 transition cursor-pointer disabled:opacity-40"
									title="Approve request"
								>
									Approve
								</button>
							{/if}

							{#if req.status !== 'completed'}
								<button
									type="button"
									disabled={busyId === req.id}
									onclick={() => setStatus(req.id, 'completed')}
									class="rounded-lg bg-neutral-800 hover:bg-emerald-900/60 border border-neutral-700 hover:border-emerald-500/40 px-2.5 py-1.5 text-[11px] font-semibold text-emerald-300 transition cursor-pointer disabled:opacity-40"
									title="Mark as added to Vault"
								>
									Done
								</button>
							{/if}

							{#if req.status !== 'rejected'}
								<button
									type="button"
									disabled={busyId === req.id}
									onclick={() => setStatus(req.id, 'rejected')}
									class="rounded-lg bg-neutral-800 hover:bg-rose-900/60 border border-neutral-700 hover:border-rose-500/40 px-2.5 py-1.5 text-[11px] font-semibold text-rose-300 transition cursor-pointer disabled:opacity-40"
									title="Reject request"
								>
									Reject
								</button>
							{/if}

							<button
								type="button"
								disabled={busyId === req.id}
								onclick={() => removeRequest(req.id)}
								class="p-1.5 rounded-lg text-neutral-500 hover:text-rose-400 hover:bg-neutral-800 transition cursor-pointer disabled:opacity-40"
								title="Delete request"
							>
								<Trash2 class="w-4 h-4" />
							</button>
						{:else if isOwner && req.status === 'pending'}
							<button
								type="button"
								disabled={busyId === req.id}
								onclick={() => removeRequest(req.id)}
								class="inline-flex items-center gap-1 rounded-lg bg-neutral-800 hover:bg-rose-950/60 border border-neutral-700 px-2.5 py-1.5 text-[11px] font-semibold text-neutral-300 hover:text-rose-300 transition cursor-pointer disabled:opacity-40"
							>
								<Trash2 class="w-3.5 h-3.5" />
								<span>Cancel</span>
							</button>
						{/if}
					</div>
				</div>
			{/each}
		</div>
	{/if}
</div>
