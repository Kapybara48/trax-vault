<script lang="ts">
	import { invalidateAll } from '$app/navigation';
	import type { PageData } from './$types.js';
	import type { MusicRequest, MusicRequestStatus, MusicRequestType } from '$lib/server/db.js';
	import YtDlpModal from '$lib/components/YtDlpModal.svelte';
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
		Download,
		Loader2
	} from '@lucide/svelte';

	let { data }: { data: PageData } = $props();

	let requests = $state<MusicRequest[]>([...data.requests]);
	$effect(() => {
		requests = [...data.requests];
	});

	// New request form state
	let requestType = $state<MusicRequestType>('song');
	let title = $state('');
	let artist = $state('');
	let url = $state('');
	let notes = $state('');
	let submitting = $state(false);
	let formError = $state<string | null>(null);
	let formSuccess = $state<string | null>(null);

	// Filtering
	let statusFilter = $state<'all' | MusicRequestStatus>('all');
	let searchQuery = $state('');
	let busyId = $state<number | null>(null);

	// Admin 1-click yt-dlp integration
	let showYtDlpModal = $state(false);
	let ytDlpInitialUrl = $state('');

	function openYtDlpForUrl(targetUrl: string) {
		ytDlpInitialUrl = targetUrl;
		showYtDlpModal = true;
	}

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

	const hasAnyInput = $derived(
		Boolean(title.trim() || artist.trim() || url.trim() || notes.trim())
	);

	async function submitRequest(e: SubmitEvent) {
		e.preventDefault();
		if (submitting || !hasAnyInput) return;
		submitting = true;
		formError = null;
		formSuccess = null;

		try {
			const res = await fetch('/api/requests', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					request_type: requestType,
					title: title.trim(),
					artist: artist.trim(),
					url: url.trim(),
					notes: notes.trim()
				})
			});
			const resData = await res.json();
			if (!res.ok) {
				formError = resData.error || 'Failed to submit request';
				return;
			}
			requests = [resData.request, ...requests];
			title = '';
			artist = '';
			url = '';
			notes = '';
			formSuccess = 'Request submitted!';
			setTimeout(() => (formSuccess = null), 3000);
			await invalidateAll();
		} catch (err: any) {
			formError = err?.message || 'Network error';
		} finally {
			submitting = false;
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

<div class="mx-auto max-w-5xl px-4 py-6 sm:px-6 space-y-5">
	<!-- Header -->
	<div class="flex items-center justify-between gap-3">
		<div class="flex items-center gap-2.5">
			<div class="w-9 h-9 rounded-xl bg-emerald-950/80 border border-emerald-500/40 flex items-center justify-center text-emerald-400">
				<Inbox class="w-5 h-5" />
			</div>
			<div>
				<h1 class="text-xl sm:text-2xl font-black text-white tracking-tight">Music Requests</h1>
				<p class="text-xs text-neutral-400">Request songs or albums to be added to the Vault</p>
			</div>
		</div>
	</div>

	<!-- Submit Request Card -->
	<form
		onsubmit={submitRequest}
		class="rounded-2xl border border-neutral-800 bg-neutral-900/60 p-4 sm:p-5 space-y-3.5 shadow-lg"
	>
		<div class="flex flex-wrap items-center justify-between gap-2">
			<span class="text-xs font-bold uppercase tracking-wider text-neutral-300">New Request</span>
			<div class="flex items-center rounded-xl bg-neutral-950 border border-neutral-800 p-0.5 text-xs font-semibold">
				<button
					type="button"
					onclick={() => (requestType = 'song')}
					class="flex items-center gap-1.5 px-3 py-1 rounded-lg transition cursor-pointer {requestType === 'song'
						? 'bg-emerald-600 text-white'
						: 'text-neutral-400 hover:text-white'}"
				>
					<Music class="w-3.5 h-3.5" />
					<span>Song</span>
				</button>
				<button
					type="button"
					onclick={() => (requestType = 'album')}
					class="flex items-center gap-1.5 px-3 py-1 rounded-lg transition cursor-pointer {requestType === 'album'
						? 'bg-emerald-600 text-white'
						: 'text-neutral-400 hover:text-white'}"
				>
					<Disc3 class="w-3.5 h-3.5" />
					<span>Album</span>
				</button>
			</div>
		</div>

		<div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
			<input
				type="text"
				bind:value={title}
				placeholder={requestType === 'album' ? 'Album title' : 'Song title'}
				class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3.5 py-2 text-xs sm:text-sm text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
			/>
			<input
				type="text"
				bind:value={artist}
				placeholder="Artist name"
				class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3.5 py-2 text-xs sm:text-sm text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
			/>
		</div>

		<div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
			<div class="relative">
				<Link2 class="w-3.5 h-3.5 absolute left-3.5 top-1/2 -translate-y-1/2 text-neutral-500" />
				<input
					type="url"
					bind:value={url}
					placeholder="Reference URL (YouTube, Spotify, MusicBrainz...)"
					class="w-full rounded-xl border border-neutral-700 bg-neutral-950 pl-9 pr-3.5 py-2 text-xs sm:text-sm text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
				/>
			</div>
			<input
				type="text"
				bind:value={notes}
				placeholder="Notes (optional, e.g. explicit version, deluxe edition)"
				class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3.5 py-2 text-xs sm:text-sm text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
			/>
		</div>

		{#if formError}
			<div class="rounded-xl bg-rose-950/60 border border-rose-500/40 px-3 py-2 text-xs text-rose-300">
				{formError}
			</div>
		{/if}
		{#if formSuccess}
			<div class="rounded-xl bg-emerald-950/60 border border-emerald-500/40 px-3 py-2 text-xs text-emerald-300">
				{formSuccess}
			</div>
		{/if}

		<div class="flex items-center justify-between gap-3">
			<span class="text-[11px] text-neutral-500">Fill in at least one field.</span>
			<button
				type="submit"
				disabled={submitting || !hasAnyInput}
				class="flex items-center gap-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-500 px-5 py-2 text-xs font-bold text-white shadow-md shadow-emerald-600/20 transition cursor-pointer disabled:opacity-50"
			>
				{#if submitting}
					<Loader2 class="w-3.5 h-3.5 animate-spin" />
					<span>Submitting...</span>
				{:else}
					<Plus class="w-4 h-4" />
					<span>Submit Request</span>
				{/if}
			</button>
		</div>
	</form>

	<!-- Filter & Search Bar -->
	<div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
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
			<p class="text-xs text-neutral-500">Submit a song or album above to get started.</p>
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
							{#if req.url}
								<button
									type="button"
									onclick={() => openYtDlpForUrl(req.url!)}
									class="inline-flex items-center gap-1 rounded-lg bg-emerald-950/70 hover:bg-emerald-900/70 border border-emerald-600/50 px-2.5 py-1.5 text-[11px] font-bold text-emerald-300 transition cursor-pointer"
									title="Download audio from this URL using yt-dlp"
								>
									<Download class="w-3.5 h-3.5" />
									<span>yt-dlp</span>
								</button>
							{/if}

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

{#if data.isAdmin}
	<YtDlpModal bind:open={showYtDlpModal} initialUrl={ytDlpInitialUrl} />
{/if}
