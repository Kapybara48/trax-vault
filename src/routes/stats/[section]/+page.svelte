<script lang="ts">
	import { goto } from '$app/navigation';
	import type { PageData } from './$types.js';
	import {
		ArrowLeft,
		Music,
		User,
		Disc3,
		History,
		Play,
		Search
	} from '@lucide/svelte';
	import CustomSelect from '$lib/components/CustomSelect.svelte';

	let { data }: { data: PageData } = $props();

	type RangeKey = 'today' | '7d' | '30d' | 'year' | 'all';
	const RANGES: Array<{ key: RangeKey; label: string }> = [
		{ key: 'today', label: 'Today' },
		{ key: '7d', label: '7 Days' },
		{ key: '30d', label: '30 Days' },
		{ key: 'year', label: 'This Year' },
		{ key: 'all', label: 'All Time' }
	];

	let range = $state<RangeKey>('30d');
	let targetSelection = $state<string>('me');
	let searchText = $state<string>('');

	$effect(() => {
		range = data.range;
		targetSelection = data.targetSelection;
		searchText = data.songQuery || '';
	});

	function updateUrl(nextRange = range, nextTarget = targetSelection) {
		const params = new URLSearchParams({ range: nextRange });
		if (data.isAdmin) {
			if (nextTarget === 'all') params.set('scope', 'all');
			else if (nextTarget.startsWith('user:')) params.set('userId', nextTarget.slice(5));
			else params.set('scope', 'me');
		}
		goto(`/stats/${data.section}?${params.toString()}`);
	}

	function formatTimeShort(ms: number): string {
		if (!ms || ms < 1000) return '0s';
		const totalSec = Math.floor(ms / 1000);
		const hours = Math.floor(totalSec / 3600);
		const mins = Math.floor((totalSec % 3600) / 60);
		const secs = totalSec % 60;
		if (hours > 0) return `${hours}h ${mins}m`;
		if (mins > 0) return `${mins}m ${secs}s`;
		return `${secs}s`;
	}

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

	const sectionTitle = $derived(
		data.section === 'songs'
			? 'All Top Songs'
			: data.section === 'artists'
				? 'All Top Artists'
				: data.section === 'albums'
					? 'All Top Albums'
					: 'All Listening History'
	);

	const qLower = $derived(searchText.trim().toLowerCase());

	const filteredSongs = $derived(
		qLower
			? data.stats.topSongs.filter(
					(s: any) =>
						s.title.toLowerCase().includes(qLower) ||
						s.artist.toLowerCase().includes(qLower) ||
						(s.albumTitle && s.albumTitle.toLowerCase().includes(qLower))
				)
			: data.stats.topSongs
	);

	const filteredArtists = $derived(
		qLower
			? data.stats.topArtists.filter((a: any) => a.artist.toLowerCase().includes(qLower))
			: data.stats.topArtists
	);

	const filteredAlbums = $derived(
		qLower
			? data.stats.topAlbums.filter(
					(a: any) =>
						a.title.toLowerCase().includes(qLower) || a.artist.toLowerCase().includes(qLower)
				)
			: data.stats.topAlbums
	);

	const filteredRecent = $derived(
		qLower
			? data.stats.recentPlays.filter(
					(ev: any) =>
						ev.title.toLowerCase().includes(qLower) || ev.artist.toLowerCase().includes(qLower)
				)
			: data.stats.recentPlays
	);
</script>

<svelte:head>
	<title>{sectionTitle} &mdash; Trax Vault</title>
</svelte:head>

<div class="mx-auto max-w-5xl px-3 sm:px-6 py-5 space-y-4">
	<!-- Header -->
	<div class="rounded-2xl border border-neutral-800/80 bg-neutral-900/70 p-4 flex flex-wrap items-center justify-between gap-3">
		<div class="flex items-center gap-3">
			<a
				href="/stats"
				class="p-2 rounded-xl bg-neutral-950 border border-neutral-800 text-neutral-400 hover:text-white hover:border-neutral-700 transition"
				title="Back to Stats"
			>
				<ArrowLeft class="w-4 h-4" />
			</a>
			<div class="flex items-center gap-2">
				{#if data.section === 'songs'}
					<Music class="w-5 h-5 text-emerald-400" />
				{:else if data.section === 'artists'}
					<User class="w-5 h-5 text-emerald-400" />
				{:else if data.section === 'albums'}
					<Disc3 class="w-5 h-5 text-emerald-400" />
				{:else}
					<History class="w-5 h-5 text-emerald-400" />
				{/if}
				<h1 class="text-base sm:text-lg font-black text-white tracking-tight">{sectionTitle}</h1>
			</div>
		</div>

		<div class="flex flex-wrap items-center gap-2">
			{#if data.isAdmin}
				<CustomSelect
					bind:value={targetSelection}
					onchange={(val) => updateUrl(range, String(val))}
					ariaLabel="Select user statistics"
					class="font-semibold"
					options={[
						{ value: 'me', label: 'My Stats' },
						{ value: 'all', label: 'All Users' },
						...data.users.map((u: any) => ({ value: `user:${u.id}`, label: u.username }))
					]}
				/>
			{/if}

			<div class="flex items-center rounded-xl bg-neutral-950 border border-neutral-800 p-0.5 text-[11px] font-semibold">
				{#each RANGES as r}
					<button
						type="button"
						onclick={() => {
							range = r.key;
							updateUrl(r.key, targetSelection);
						}}
						class="px-2.5 py-1 rounded-lg transition cursor-pointer {range === r.key
							? 'bg-emerald-950 text-emerald-300 border border-emerald-600/50'
							: 'text-neutral-400 hover:text-white'}"
					>
						{r.label}
					</button>
				{/each}
			</div>
		</div>
	</div>

	<!-- Search -->
	<div class="relative">
		<Search class="w-4 h-4 absolute left-3.5 top-1/2 -translate-y-1/2 text-neutral-500" />
		<input
			type="text"
			bind:value={searchText}
			placeholder="Filter {data.section}..."
			class="w-full rounded-xl bg-neutral-900/80 border border-neutral-800 pl-10 pr-4 py-2.5 text-sm text-white placeholder-neutral-500 focus:outline-none focus:border-emerald-500/60"
		/>
	</div>

	<!-- Full List -->
	<div class="rounded-2xl border border-neutral-800/80 bg-neutral-900/70 p-3 sm:p-4">
		{#if data.section === 'songs'}
			{#if filteredSongs.length === 0}
				<div class="py-12 text-center text-sm text-neutral-500">No songs found.</div>
			{:else}
				<div class="divide-y divide-neutral-800/60">
					{#each filteredSongs as song, idx}
						<div class="py-2.5 flex items-center justify-between gap-3 hover:bg-neutral-800/30 rounded-lg px-2 transition group">
							<div class="flex items-center gap-3 min-w-0 flex-1">
								<span class="w-7 text-right text-xs font-mono text-neutral-500 shrink-0">{idx + 1}</span>
								<button
									type="button"
									onclick={() => goto(`/player?albumId=${song.albumId}&trackId=${song.trackId}`)}
									class="w-10 h-10 rounded-lg overflow-hidden bg-neutral-800 relative shrink-0 cursor-pointer"
									title="Play {song.title}"
								>
									{#if song.coverUrl}
										<img src={song.coverUrl} alt={song.title} class="w-full h-full object-cover" loading="lazy" />
									{:else}
										<div class="w-full h-full flex items-center justify-center text-neutral-600"><Disc3 class="w-4 h-4" /></div>
									{/if}
									<div class="absolute inset-0 bg-black/50 opacity-0 group-hover:opacity-100 flex items-center justify-center transition">
										<Play class="w-4 h-4 text-emerald-400 fill-current" />
									</div>
								</button>
								<div class="min-w-0 flex-1">
									<div class="text-sm font-semibold text-white truncate">{song.title}</div>
									<div class="text-xs text-neutral-400 truncate">
										{song.artist}{song.albumTitle ? ` • ${song.albumTitle}` : ''}
									</div>
								</div>
							</div>
							<div class="text-right shrink-0">
								<div class="text-sm font-bold text-emerald-300 font-mono">{formatTimeShort(song.listenedMs)}</div>
								<div class="text-[11px] text-neutral-500">
									{song.playCount} {song.playCount === 1 ? 'play' : 'plays'}
								</div>
							</div>
						</div>
					{/each}
				</div>
			{/if}
		{:else if data.section === 'artists'}
			{#if filteredArtists.length === 0}
				<div class="py-12 text-center text-sm text-neutral-500">No artists found.</div>
			{:else}
				<div class="divide-y divide-neutral-800/60">
					{#each filteredArtists as a, idx}
						<button
							type="button"
							onclick={() => goto(`/player?artist=${encodeURIComponent(a.artist)}`)}
							class="w-full py-2.5 px-2 flex items-center justify-between gap-3 rounded-lg hover:bg-neutral-800/40 transition text-left cursor-pointer"
						>
							<div class="flex items-center gap-3 min-w-0">
								<span class="w-7 text-right text-xs font-mono text-neutral-500 shrink-0">{idx + 1}</span>
								<div class="w-10 h-10 rounded-full overflow-hidden bg-neutral-800 shrink-0">
									{#if a.avatarUrl || a.fallbackCoverUrl}
										<img src={a.avatarUrl || a.fallbackCoverUrl} alt={a.artist} class="w-full h-full object-cover" loading="lazy" />
									{:else}
										<div class="w-full h-full flex items-center justify-center text-neutral-600"><User class="w-4 h-4" /></div>
									{/if}
								</div>
								<div class="min-w-0">
									<div class="text-sm font-semibold text-white truncate">{a.artist}</div>
									<div class="text-xs text-neutral-500">{a.playCount} plays &bull; {a.uniqueTracks} tracks</div>
								</div>
							</div>
							<span class="text-sm font-bold text-emerald-300 font-mono shrink-0">{formatTimeShort(a.listenedMs)}</span>
						</button>
					{/each}
				</div>
			{/if}
		{:else if data.section === 'albums'}
			{#if filteredAlbums.length === 0}
				<div class="py-12 text-center text-sm text-neutral-500">No albums found.</div>
			{:else}
				<div class="divide-y divide-neutral-800/60">
					{#each filteredAlbums as alb, idx}
						<button
							type="button"
							onclick={() => goto(`/player?albumId=${alb.albumId}`)}
							class="w-full py-2.5 px-2 flex items-center justify-between gap-3 rounded-lg hover:bg-neutral-800/40 transition text-left cursor-pointer"
						>
							<div class="flex items-center gap-3 min-w-0">
								<span class="w-7 text-right text-xs font-mono text-neutral-500 shrink-0">{idx + 1}</span>
								<div class="w-10 h-10 rounded-lg overflow-hidden bg-neutral-800 shrink-0">
									{#if alb.coverUrl}
										<img src={alb.coverUrl} alt={alb.title} class="w-full h-full object-cover" loading="lazy" />
									{:else}
										<div class="w-full h-full flex items-center justify-center text-neutral-600"><Disc3 class="w-4 h-4" /></div>
									{/if}
								</div>
								<div class="min-w-0">
									<div class="text-sm font-semibold text-white truncate">{alb.title}</div>
									<div class="text-xs text-neutral-500 truncate">{alb.artist} &bull; {alb.playCount} plays</div>
								</div>
							</div>
							<span class="text-sm font-bold text-emerald-300 font-mono shrink-0">{formatTimeShort(alb.listenedMs)}</span>
						</button>
					{/each}
				</div>
			{/if}
		{:else}
			{#if filteredRecent.length === 0}
				<div class="py-12 text-center text-sm text-neutral-500">No listening history found.</div>
			{:else}
				<div class="divide-y divide-neutral-800/60">
					{#each filteredRecent as ev, idx}
						<button
							type="button"
							onclick={() => goto(`/player?albumId=${ev.albumId}&trackId=${ev.trackId}`)}
							class="w-full py-2.5 px-2 flex items-center justify-between gap-3 rounded-lg hover:bg-neutral-800/40 transition text-left cursor-pointer"
						>
							<div class="flex items-center gap-3 min-w-0 flex-1">
								<span class="w-7 text-right text-xs font-mono text-neutral-500 shrink-0">{idx + 1}</span>
								<div class="w-10 h-10 rounded-lg overflow-hidden bg-neutral-800 shrink-0">
									{#if ev.coverUrl}
										<img src={ev.coverUrl} alt={ev.title} class="w-full h-full object-cover" loading="lazy" />
									{:else}
										<div class="w-full h-full flex items-center justify-center text-neutral-600"><Disc3 class="w-4 h-4" /></div>
									{/if}
								</div>
								<div class="min-w-0 flex-1">
									<div class="text-sm font-semibold text-white truncate">{ev.title}</div>
									<div class="text-xs text-neutral-500 truncate">
										{ev.artist} &bull; {formatRelativeTime(ev.playedAt)}
									</div>
								</div>
							</div>
							<div class="text-right shrink-0">
								<span class="text-sm font-mono text-emerald-300 font-semibold">{formatTimeShort(ev.listenedMs)}</span>
								<span class="block text-[10px] uppercase text-neutral-500">{ev.source}</span>
							</div>
						</button>
					{/each}
				</div>
			{/if}
		{/if}
	</div>
</div>
