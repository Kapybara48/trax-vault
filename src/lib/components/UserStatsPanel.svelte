<script lang="ts">
	import { onMount } from 'svelte';
	import {
		BarChart3,
		Clock,
		Flame,
		Music,
		Disc3,
		User,
		Sparkles,
		Search,
		Play,
		RefreshCw,
		X,
		CheckCircle2,
		SkipForward,
		Headphones,
		History,
		ArrowRight
	} from '@lucide/svelte';
	import CustomSelect from '$lib/components/CustomSelect.svelte';

	interface Props {
		isAdmin?: boolean;
		onClose?: () => void;
		onPlayTrackId?: (trackId: number, albumId: number) => void;
		onOpenAlbumId?: (albumId: number) => void;
		onOpenArtistName?: (artistName: string) => void;
	}

	let {
		isAdmin = false,
		onClose,
		onPlayTrackId,
		onOpenAlbumId,
		onOpenArtistName
	}: Props = $props();

	type RangeKey = 'today' | '7d' | '30d' | 'year' | 'all';
	const RANGES: Array<{ key: RangeKey; label: string }> = [
		{ key: 'today', label: 'Today' },
		{ key: '7d', label: '7 Days' },
		{ key: '30d', label: '30 Days' },
		{ key: 'year', label: 'This Year' },
		{ key: 'all', label: 'All Time' }
	];

	let range = $state<RangeKey>('30d');
	// Admin user target: 'me' | 'all' | 'user:<id>'
	let targetSelection = $state<string>('me');
	let availableUsers = $state<Array<{ id: number; username: string; role: string }>>([]);
	let songQuery = $state('');
	let loading = $state(true);
	let error = $state<string | null>(null);
	let stats = $state<any>(null);
	let searchTimer: ReturnType<typeof setTimeout> | null = null;

	function buildStatsQueryParams(extra?: Record<string, string>): URLSearchParams {
		const params = new URLSearchParams({ range });
		if (isAdmin) {
			if (targetSelection === 'all') {
				params.set('scope', 'all');
			} else if (targetSelection.startsWith('user:')) {
				params.set('userId', targetSelection.slice(5));
			} else {
				params.set('scope', 'me');
			}
		} else {
			params.set('scope', 'me');
		}
		if (extra) {
			for (const [k, v] of Object.entries(extra)) {
				if (v) params.set(k, v);
			}
		}
		return params;
	}

	function sectionHref(section: 'songs' | 'artists' | 'albums' | 'recent'): string {
		const params = buildStatsQueryParams(
			section === 'songs' && songQuery.trim() ? { q: songQuery.trim() } : undefined
		);
		return `/stats/${section}?${params.toString()}`;
	}

	const headerTitle = $derived.by(() => {
		if (!isAdmin || targetSelection === 'me') return 'Your Listening Statistics';
		if (targetSelection === 'all') return 'All Users Listening Statistics';
		const uid = Number(targetSelection.slice(5));
		const found = availableUsers.find((u) => u.id === uid);
		return found ? `${found.username}'s Listening Statistics` : 'User Listening Statistics';
	});

	function formatTimeLong(ms: number): string {
		if (!ms || ms < 1000) return '0m';
		const totalSec = Math.floor(ms / 1000);
		const days = Math.floor(totalSec / 86400);
		const hours = Math.floor((totalSec % 86400) / 3600);
		const mins = Math.floor((totalSec % 3600) / 60);
		const secs = totalSec % 60;
		if (days > 0) return `${days}d ${hours}h ${mins}m`;
		if (hours > 0) return `${hours}h ${mins}m`;
		if (mins > 0) return `${mins}m ${secs}s`;
		return `${secs}s`;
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

	async function fetchStats() {
		loading = true;
		error = null;
		try {
			const params = buildStatsQueryParams(songQuery.trim() ? { q: songQuery.trim() } : undefined);
			const res = await fetch(`/api/stats/me?${params.toString()}`, { cache: 'no-store' });
			if (!res.ok) {
				const errBody = await res.json().catch(() => ({}));
				throw new Error(errBody.error || `HTTP ${res.status}`);
			}
			const payload = await res.json();
			stats = payload;
			if (Array.isArray(payload.users)) {
				availableUsers = payload.users;
			}
		} catch (e: any) {
			error = e?.message || 'Failed to load listening statistics';
		} finally {
			loading = false;
		}
	}

	function handleSearchInput() {
		if (searchTimer) clearTimeout(searchTimer);
		searchTimer = setTimeout(() => {
			fetchStats();
		}, 220);
	}

	onMount(() => {
		fetchStats();
		return () => {
			if (searchTimer) clearTimeout(searchTimer);
		};
	});

	const fidelityTotal = $derived(
		stats ? (stats.fidelity.hiResMs || 0) + (stats.fidelity.losslessMs || 0) + (stats.fidelity.lossyMs || 0) : 0
	);
	const hiResPct = $derived(fidelityTotal > 0 ? Math.round((stats.fidelity.hiResMs / fidelityTotal) * 100) : 0);
	const losslessPct = $derived(fidelityTotal > 0 ? Math.round((stats.fidelity.losslessMs / fidelityTotal) * 100) : 0);
	const lossyPct = $derived(fidelityTotal > 0 ? Math.max(0, 100 - hiResPct - losslessPct) : 0);

	const maxHourlyMs = $derived(
		stats?.hourly ? Math.max(1, ...stats.hourly.map((h: any) => h.listenedMs || 0)) : 1
	);
	const maxDailyMs = $derived(
		stats?.dailyTrend?.length ? Math.max(1, ...stats.dailyTrend.map((d: any) => d.listenedMs || 0)) : 1
	);
	const maxGenreMs = $derived(
		stats?.topGenres?.length ? Math.max(1, ...stats.topGenres.map((g: any) => g.listenedMs || 0)) : 1
	);
</script>

<div class="flex flex-col h-full min-h-0 bg-neutral-950/60">
	<!-- Top Bar -->
	<div class="px-4 sm:px-6 py-3.5 border-b border-neutral-800/70 flex flex-wrap items-center justify-between gap-3 shrink-0 bg-neutral-900/60">
		<div class="flex items-center gap-2.5">
			<div class="w-9 h-9 rounded-xl bg-emerald-950/80 border border-emerald-500/40 flex items-center justify-center text-emerald-400">
				<BarChart3 class="w-5 h-5" />
			</div>
			<h2 class="text-sm sm:text-base font-black text-white tracking-tight">
				{headerTitle}
			</h2>
		</div>

		<div class="flex flex-wrap items-center gap-2">
			{#if isAdmin}
				<CustomSelect
					bind:value={targetSelection}
					onchange={() => fetchStats()}
					ariaLabel="Select user statistics"
					class="font-semibold"
					options={[
						{ value: 'me', label: 'My Stats' },
						{ value: 'all', label: 'All Users' },
						...availableUsers.map((u) => ({ value: `user:${u.id}`, label: u.username }))
					]}
				/>
			{/if}

			<div class="flex items-center rounded-xl bg-neutral-950 border border-neutral-800 p-0.5 text-[11px] font-semibold">
				{#each RANGES as r}
					<button
						type="button"
						onclick={() => { range = r.key; fetchStats(); }}
						class="px-2.5 py-1 rounded-lg transition cursor-pointer {range === r.key ? 'bg-emerald-950 text-emerald-300 border border-emerald-600/50' : 'text-neutral-400 hover:text-white'}"
					>
						{r.label}
					</button>
				{/each}
			</div>

			<button
				type="button"
				onclick={() => fetchStats()}
				class="p-2 rounded-xl bg-neutral-900 hover:bg-neutral-800 border border-neutral-800 text-neutral-300 hover:text-white transition cursor-pointer"
				title="Refresh Stats"
			>
				<RefreshCw class="w-4 h-4 {loading ? 'animate-spin text-emerald-400' : ''}" />
			</button>

			{#if onClose}
				<button
					type="button"
					onclick={onClose}
					class="p-2 rounded-xl bg-neutral-900 hover:bg-neutral-800 border border-neutral-800 text-neutral-400 hover:text-white transition cursor-pointer"
					title="Back to Player"
				>
					<X class="w-4 h-4" />
				</button>
			{/if}
		</div>
	</div>

	<!-- Scrollable Content -->
	<div class="flex-1 overflow-y-auto min-h-0 p-4 sm:p-6 space-y-5">
		{#if error}
			<div class="p-4 rounded-xl bg-rose-950/60 border border-rose-500/40 text-rose-300 text-xs">
				{error}
			</div>
		{:else if loading && !stats}
			<div class="flex items-center justify-center py-20 text-neutral-400 text-xs gap-2">
				<RefreshCw class="w-4 h-4 animate-spin text-emerald-400" />
				<span>Calculating listening statistics...</span>
			</div>
		{:else if stats}
			<!-- KPI Overview Grid -->
			<div class="grid grid-cols-2 lg:grid-cols-4 gap-3">
				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-1">
					<div class="flex items-center justify-between text-[11px] font-semibold text-neutral-400">
						<span>Time Listened</span>
						<Clock class="w-4 h-4 text-emerald-400" />
					</div>
					<div class="text-2xl sm:text-3xl font-black text-white tracking-tight">
						{formatTimeLong(stats.overview.totalListenedMs)}
					</div>
					<div class="text-[11px] text-neutral-400">
						Avg {formatTimeShort(stats.overview.dailyAvgMs)} / active day
					</div>
				</div>

				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-1">
					<div class="flex items-center justify-between text-[11px] font-semibold text-neutral-400">
						<span>Tracks Played</span>
						<Headphones class="w-4 h-4 text-emerald-400" />
					</div>
					<div class="text-2xl sm:text-3xl font-black text-white tracking-tight">
						{stats.overview.totalPlays.toLocaleString()}
					</div>
					<div class="text-[11px] text-neutral-400">
						{stats.overview.uniqueTracks} songs &bull; {stats.overview.uniqueArtists} artists
					</div>
				</div>

				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-1">
					<div class="flex items-center justify-between text-[11px] font-semibold text-neutral-400">
						<span>Listening Streak</span>
						<Flame class="w-4 h-4 text-amber-400" />
					</div>
					<div class="text-2xl sm:text-3xl font-black text-white tracking-tight">
						{stats.overview.currentStreakDays} <span class="text-sm font-semibold text-neutral-400">days</span>
					</div>
					<div class="text-[11px] text-neutral-400">
						Longest streak: <span class="text-amber-300 font-semibold">{stats.overview.longestStreakDays}d</span>
					</div>
				</div>

				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-1">
					<div class="flex items-center justify-between text-[11px] font-semibold text-neutral-400">
						<span>Listening Persona</span>
						<Sparkles class="w-4 h-4 text-teal-400" />
					</div>
					<div class="text-lg sm:text-xl font-black text-emerald-300 tracking-tight truncate">
						{stats.overview.listenerPersona}
					</div>
					<div class="text-[11px] text-neutral-400">
						{stats.overview.activeDays} active days &bull; {stats.overview.uniqueAlbums} albums
					</div>
				</div>
			</div>

			<!-- Audiophile Fidelity + Completion/Skip Row -->
			<div class="grid grid-cols-1 lg:grid-cols-2 gap-4">
				<!-- Fidelity Breakdown -->
				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-3">
					<div class="flex items-center justify-between">
						<h3 class="text-xs font-bold uppercase tracking-wider text-neutral-300">Audio Fidelity Breakdown</h3>
						<span class="text-[11px] text-neutral-500">By listening time</span>
					</div>
					<div class="h-3 w-full rounded-full bg-neutral-950 overflow-hidden flex border border-neutral-800">
						{#if hiResPct > 0}
							<div style="width: {hiResPct}%" class="bg-amber-400 h-full" title="Hi-Res Lossless: {hiResPct}%"></div>
						{/if}
						{#if losslessPct > 0}
							<div style="width: {losslessPct}%" class="bg-emerald-500 h-full" title="CD Lossless: {losslessPct}%"></div>
						{/if}
						{#if lossyPct > 0 && fidelityTotal > 0}
							<div style="width: {lossyPct}%" class="bg-neutral-500 h-full" title="Lossy: {lossyPct}%"></div>
						{/if}
					</div>
					<div class="grid grid-cols-3 gap-2 text-xs">
						<div class="p-2 rounded-xl bg-neutral-950/70 border border-neutral-800/70">
							<div class="flex items-center gap-1.5 text-[10px] text-amber-300 font-bold">
								<span class="w-2 h-2 rounded-full bg-amber-400"></span> Hi-Res
							</div>
							<div class="font-bold text-white mt-0.5">{hiResPct}%</div>
							<div class="text-[10px] text-neutral-500">{formatTimeShort(stats.fidelity.hiResMs)}</div>
						</div>
						<div class="p-2 rounded-xl bg-neutral-950/70 border border-neutral-800/70">
							<div class="flex items-center gap-1.5 text-[10px] text-emerald-300 font-bold">
								<span class="w-2 h-2 rounded-full bg-emerald-500"></span> Lossless
							</div>
							<div class="font-bold text-white mt-0.5">{losslessPct}%</div>
							<div class="text-[10px] text-neutral-500">{formatTimeShort(stats.fidelity.losslessMs)}</div>
						</div>
						<div class="p-2 rounded-xl bg-neutral-950/70 border border-neutral-800/70">
							<div class="flex items-center gap-1.5 text-[10px] text-neutral-400 font-bold">
								<span class="w-2 h-2 rounded-full bg-neutral-500"></span> Lossy
							</div>
							<div class="font-bold text-white mt-0.5">{fidelityTotal > 0 ? lossyPct : 0}%</div>
							<div class="text-[10px] text-neutral-500">{formatTimeShort(stats.fidelity.lossyMs)}</div>
						</div>
					</div>
				</div>

				<!-- Completion vs Skip Rate -->
				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-3">
					<div class="flex items-center justify-between">
						<h3 class="text-xs font-bold uppercase tracking-wider text-neutral-300">Completion vs. Skip Rate</h3>
						<span class="text-[11px] text-neutral-500">≥ 80% listened vs &lt; 30s</span>
					</div>
					<div class="grid grid-cols-2 gap-3 pt-1">
						<div class="p-3 rounded-xl bg-emerald-950/40 border border-emerald-700/40 flex items-center gap-3">
							<CheckCircle2 class="w-7 h-7 text-emerald-400 shrink-0" />
							<div>
								<div class="text-xl font-black text-emerald-300">{stats.overview.completionRate}%</div>
								<div class="text-[11px] text-neutral-400">{stats.overview.completedPlays} completed</div>
							</div>
						</div>
						<div class="p-3 rounded-xl bg-neutral-950/70 border border-neutral-800 flex items-center gap-3">
							<SkipForward class="w-7 h-7 text-neutral-400 shrink-0" />
							<div>
								<div class="text-xl font-black text-neutral-200">{stats.overview.skipRate}%</div>
								<div class="text-[11px] text-neutral-400">{stats.overview.skippedPlays} skipped early</div>
							</div>
						</div>
					</div>
				</div>
			</div>

			<!-- Charts: 24-Hour Clock + Daily Activity -->
			<div class="grid grid-cols-1 lg:grid-cols-2 gap-4">
				<!-- 24h Listening Clock -->
				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-3">
					<div class="flex items-center justify-between">
						<h3 class="text-xs font-bold uppercase tracking-wider text-neutral-300">Listening Clock (24h UTC)</h3>
						<span class="text-[11px] text-emerald-400 font-semibold">Peak: {String(stats.overview.peakHour).padStart(2, '0')}:00</span>
					</div>
					<div class="h-28 flex items-end gap-1 pt-2">
						{#each stats.hourly as h}
							{@const pct = h.listenedMs > 0 ? Math.max(8, Math.round((h.listenedMs / maxHourlyMs) * 100)) : 3}
							<div class="flex-1 flex flex-col items-center gap-1 h-full justify-end group" title="{String(h.hour).padStart(2, '0')}:00 — {formatTimeShort(h.listenedMs)}">
								<div
									class="w-full rounded-t-sm transition-all {h.listenedMs > 0 ? 'bg-emerald-500/80 group-hover:bg-emerald-400' : 'bg-neutral-800/60'}"
									style="height: {pct}%"
								></div>
							</div>
						{/each}
					</div>
					<div class="flex justify-between text-[10px] text-neutral-500 font-mono">
						<span>00:00</span>
						<span>06:00</span>
						<span>12:00</span>
						<span>18:00</span>
						<span>23:00</span>
					</div>
				</div>

				<!-- Daily Listening Trend -->
				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-3">
					<div class="flex items-center justify-between">
						<h3 class="text-xs font-bold uppercase tracking-wider text-neutral-300">Daily Listening Trend</h3>
						<span class="text-[11px] text-neutral-500">{stats.dailyTrend.length} active days shown</span>
					</div>
					{#if stats.dailyTrend.length === 0}
						<div class="h-28 flex items-center justify-center text-xs text-neutral-500">
							Play some music to see your daily trend!
						</div>
					{:else}
						<div class="h-28 flex items-end gap-1 pt-2">
							{#each stats.dailyTrend.slice(-30) as d}
								{@const pct = Math.max(8, Math.round((d.listenedMs / maxDailyMs) * 100))}
								<div
									class="flex-1 h-full flex items-end group"
									title="{d.day}: {formatTimeShort(d.listenedMs)} ({d.playCount} plays)"
								>
									<div
										class="w-full rounded-t-sm bg-teal-500/80 group-hover:bg-emerald-400 transition-all"
										style="height: {pct}%"
									></div>
								</div>
							{/each}
						</div>
						<div class="flex justify-between text-[10px] text-neutral-500 font-mono">
							<span>{stats.dailyTrend[Math.max(0, stats.dailyTrend.length - 30)]?.day}</span>
							<span>{stats.dailyTrend[stats.dailyTrend.length - 1]?.day}</span>
						</div>
					{/if}
				</div>
			</div>

			<!-- Top Songs + Specific Song Lookup -->
			<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-3">
				<div class="flex flex-wrap items-center justify-between gap-2">
					<div class="flex items-center gap-2">
						<Music class="w-4 h-4 text-emerald-400" />
						<h3 class="text-xs font-bold uppercase tracking-wider text-neutral-200">
							Top Songs &amp; Specific Song Time Listened
						</h3>
					</div>
					<div class="relative w-full sm:w-64">
						<Search class="w-3.5 h-3.5 absolute left-3 top-1/2 -translate-y-1/2 text-neutral-500" />
						<input
							type="text"
							bind:value={songQuery}
							oninput={handleSearchInput}
							placeholder="Look up any specific song..."
							class="w-full bg-neutral-950 text-xs text-white placeholder-neutral-500 rounded-xl pl-8 pr-3 py-1.5 border border-neutral-800 focus:outline-none focus:border-emerald-500/60"
						/>
					</div>
				</div>

				{#if stats.topSongs.length === 0}
					<div class="py-8 text-center text-xs text-neutral-500">
						{songQuery.trim() ? `No listening history found matching "${songQuery}".` : 'No song listening data yet for this timeframe.'}
					</div>
				{:else}
					<div class="divide-y divide-neutral-800/60">
						{#each stats.topSongs.slice(0, 10) as song, idx}
							<div class="py-2 flex items-center justify-between gap-3 hover:bg-neutral-800/30 rounded-lg px-2 transition group">
								<div class="flex items-center gap-3 min-w-0 flex-1">
									<span class="w-5 text-right text-[11px] font-mono text-neutral-500 shrink-0">{idx + 1}</span>
									<button
										type="button"
										onclick={() => onPlayTrackId?.(song.trackId, song.albumId)}
										class="w-9 h-9 rounded-lg overflow-hidden bg-neutral-800 relative shrink-0 cursor-pointer"
										title="Play {song.title}"
									>
										{#if song.coverUrl}
											<img src={song.coverUrl} alt={song.title} class="w-full h-full object-cover" loading="lazy" />
										{:else}
											<div class="w-full h-full flex items-center justify-center text-neutral-600">
												<Disc3 class="w-4 h-4" />
											</div>
										{/if}
										<div class="absolute inset-0 bg-black/50 opacity-0 group-hover:opacity-100 flex items-center justify-center transition">
											<Play class="w-4 h-4 text-emerald-400 fill-current" />
										</div>
									</button>
									<div class="min-w-0 flex-1">
										<div class="text-xs font-semibold text-white truncate">{song.title}</div>
										<div class="text-[11px] text-neutral-400 truncate">
											{song.artist}{song.albumTitle ? ` • ${song.albumTitle}` : ''}
										</div>
									</div>
								</div>
								<div class="text-right shrink-0">
									<div class="text-xs font-bold text-emerald-300 font-mono">{formatTimeShort(song.listenedMs)}</div>
									<div class="text-[10px] text-neutral-500">
										{song.playCount} {song.playCount === 1 ? 'play' : 'plays'}
									</div>
								</div>
							</div>
						{/each}
					</div>
					<a
						href={sectionHref('songs')}
						class="mt-2 w-full flex items-center justify-center gap-1.5 py-2 rounded-xl bg-neutral-950/70 hover:bg-neutral-800/70 border border-neutral-800 text-xs font-semibold text-emerald-400 hover:text-emerald-300 transition"
					>
						<span>Show All Songs</span>
						<ArrowRight class="w-3.5 h-3.5" />
					</a>
				{/if}
			</div>

			<!-- Top Artists + Top Albums -->
			<div class="grid grid-cols-1 lg:grid-cols-2 gap-4">
				<!-- Top Artists -->
				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-3">
					<div class="flex items-center gap-2">
						<User class="w-4 h-4 text-emerald-400" />
						<h3 class="text-xs font-bold uppercase tracking-wider text-neutral-200">Top Artists</h3>
					</div>
					{#if stats.topArtists.length === 0}
						<div class="py-6 text-center text-xs text-neutral-500">No artist stats yet.</div>
					{:else}
						<div class="space-y-1.5">
							{#each stats.topArtists.slice(0, 10) as a, idx}
								<button
									type="button"
									onclick={() => onOpenArtistName?.(a.artist)}
									class="w-full flex items-center justify-between gap-3 p-2 rounded-xl hover:bg-neutral-800/40 transition text-left cursor-pointer"
								>
									<div class="flex items-center gap-2.5 min-w-0">
										<span class="w-4 text-[11px] font-mono text-neutral-500">{idx + 1}</span>
										<div class="w-8 h-8 rounded-full overflow-hidden bg-neutral-800 shrink-0">
											{#if a.avatarUrl || a.fallbackCoverUrl}
												<img src={a.avatarUrl || a.fallbackCoverUrl} alt={a.artist} class="w-full h-full object-cover" loading="lazy" />
											{:else}
												<div class="w-full h-full flex items-center justify-center text-neutral-600"><User class="w-4 h-4" /></div>
											{/if}
										</div>
										<div class="min-w-0">
											<div class="text-xs font-semibold text-white truncate">{a.artist}</div>
											<div class="text-[10px] text-neutral-500">{a.playCount} plays &bull; {a.uniqueTracks} tracks</div>
										</div>
									</div>
									<span class="text-xs font-bold text-emerald-300 font-mono shrink-0">{formatTimeShort(a.listenedMs)}</span>
								</button>
							{/each}
						</div>
						<a
							href={sectionHref('artists')}
							class="w-full flex items-center justify-center gap-1.5 py-2 rounded-xl bg-neutral-950/70 hover:bg-neutral-800/70 border border-neutral-800 text-xs font-semibold text-emerald-400 hover:text-emerald-300 transition"
						>
							<span>Show All Artists</span>
							<ArrowRight class="w-3.5 h-3.5" />
						</a>
					{/if}
				</div>

				<!-- Top Albums -->
				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-3">
					<div class="flex items-center gap-2">
						<Disc3 class="w-4 h-4 text-emerald-400" />
						<h3 class="text-xs font-bold uppercase tracking-wider text-neutral-200">Top Albums</h3>
					</div>
					{#if stats.topAlbums.length === 0}
						<div class="py-6 text-center text-xs text-neutral-500">No album stats yet.</div>
					{:else}
						<div class="space-y-1.5">
							{#each stats.topAlbums.slice(0, 10) as alb, idx}
								<button
									type="button"
									onclick={() => onOpenAlbumId?.(alb.albumId)}
									class="w-full flex items-center justify-between gap-3 p-2 rounded-xl hover:bg-neutral-800/40 transition text-left cursor-pointer"
								>
									<div class="flex items-center gap-2.5 min-w-0">
										<span class="w-4 text-[11px] font-mono text-neutral-500">{idx + 1}</span>
										<div class="w-8 h-8 rounded-lg overflow-hidden bg-neutral-800 shrink-0">
											{#if alb.coverUrl}
												<img src={alb.coverUrl} alt={alb.title} class="w-full h-full object-cover" loading="lazy" />
											{:else}
												<div class="w-full h-full flex items-center justify-center text-neutral-600"><Disc3 class="w-4 h-4" /></div>
											{/if}
										</div>
										<div class="min-w-0">
											<div class="text-xs font-semibold text-white truncate">{alb.title}</div>
											<div class="text-[10px] text-neutral-500 truncate">{alb.artist} &bull; {alb.playCount} plays</div>
										</div>
									</div>
									<span class="text-xs font-bold text-emerald-300 font-mono shrink-0">{formatTimeShort(alb.listenedMs)}</span>
								</button>
							{/each}
						</div>
						<a
							href={sectionHref('albums')}
							class="w-full flex items-center justify-center gap-1.5 py-2 rounded-xl bg-neutral-950/70 hover:bg-neutral-800/70 border border-neutral-800 text-xs font-semibold text-emerald-400 hover:text-emerald-300 transition"
						>
							<span>Show All Albums</span>
							<ArrowRight class="w-3.5 h-3.5" />
						</a>
					{/if}
				</div>
			</div>

			<!-- Top Genres + Recently Played -->
			<div class="grid grid-cols-1 lg:grid-cols-2 gap-4">
				<!-- Top Genres -->
				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-3">
					<h3 class="text-xs font-bold uppercase tracking-wider text-neutral-200">Top Genres</h3>
					{#if stats.topGenres.length === 0}
						<div class="py-6 text-center text-xs text-neutral-500">No genre data yet.</div>
					{:else}
						<div class="space-y-2.5">
							{#each stats.topGenres.slice(0, 10) as g}
								{@const pct = Math.max(4, Math.round((g.listenedMs / maxGenreMs) * 100))}
								<div class="space-y-1">
									<div class="flex justify-between text-[11px]">
										<span class="font-semibold text-neutral-200 truncate">{g.genre}</span>
										<span class="font-mono text-emerald-300 shrink-0">{formatTimeShort(g.listenedMs)}</span>
									</div>
									<div class="h-1.5 rounded-full bg-neutral-950 overflow-hidden">
										<div class="h-full bg-emerald-500 rounded-full" style="width: {pct}%"></div>
									</div>
								</div>
							{/each}
						</div>
					{/if}
				</div>

				<!-- Recently Played -->
				<div class="p-4 rounded-2xl bg-neutral-900/80 border border-neutral-800/80 space-y-3">
					<div class="flex items-center gap-2">
						<History class="w-4 h-4 text-emerald-400" />
						<h3 class="text-xs font-bold uppercase tracking-wider text-neutral-200">Recently Played</h3>
					</div>
					{#if stats.recentPlays.length === 0}
						<div class="py-6 text-center text-xs text-neutral-500">No recent listening sessions yet.</div>
					{:else}
						<div class="space-y-1.5">
							{#each stats.recentPlays.slice(0, 10) as ev}
								<button
									type="button"
									onclick={() => onPlayTrackId?.(ev.trackId, ev.albumId)}
									class="w-full flex items-center justify-between gap-2 p-2 rounded-xl hover:bg-neutral-800/40 transition text-left cursor-pointer"
								>
									<div class="min-w-0 flex-1">
										<div class="text-xs font-semibold text-white truncate">{ev.title}</div>
										<div class="text-[10px] text-neutral-500 truncate">
											{ev.artist} &bull; {formatRelativeTime(ev.playedAt)}
										</div>
									</div>
									<div class="text-right shrink-0">
										<span class="text-[11px] font-mono text-emerald-300 font-semibold">{formatTimeShort(ev.listenedMs)}</span>
										<span class="block text-[9px] uppercase text-neutral-500">{ev.source}</span>
									</div>
								</button>
							{/each}
						</div>
						<a
							href={sectionHref('recent')}
							class="w-full flex items-center justify-center gap-1.5 py-2 rounded-xl bg-neutral-950/70 hover:bg-neutral-800/70 border border-neutral-800 text-xs font-semibold text-emerald-400 hover:text-emerald-300 transition"
						>
							<span>Show All History</span>
							<ArrowRight class="w-3.5 h-3.5" />
						</a>
					{/if}
				</div>
			</div>
		{/if}
	</div>
</div>
