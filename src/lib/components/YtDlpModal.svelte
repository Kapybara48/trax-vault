<script lang="ts">
	import {
		X,
		Download,
		AlertTriangle,
		Search,
		Loader2,
		ListMusic,
		Music,
		CheckCircle2,
		Folder,
		ArrowRight
	} from '@lucide/svelte';

	interface Props {
		open: boolean;
	}

	let { open = $bindable(false) }: Props = $props();

	const WARNING_STORAGE_KEY = 'traxvault_ytdlp_warning_accepted';

	let warningAccepted = $state(false);
	let url = $state('');
	let probing = $state(false);
	let probeError = $state<string | null>(null);
	let probeResult = $state<{
		isPlaylist: boolean;
		hasListParam: boolean;
		title: string;
		artist: string;
		album: string;
		year: string | number;
		entryCount: number;
		entries: Array<{ title: string; duration: number | null }>;
	} | null>(null);

	let downloadMode = $state<'single' | 'playlist'>('single');
	let artist = $state('');
	let album = $state('');
	let year = $state('');
	let folderStyle = $state<'year_album' | 'album'>('year_album');
	let fileTemplate = $state<'index_title' | 'title'>('index_title');

	let downloading = $state(false);
	let downloadError = $state<string | null>(null);
	let downloadDone = $state(false);
	let destRelative = $state('');
	let logs = $state<string[]>([]);

	$effect(() => {
		if (open && typeof localStorage !== 'undefined') {
			warningAccepted = localStorage.getItem(WARNING_STORAGE_KEY) === '1';
		}
	});

	function acceptWarning() {
		warningAccepted = true;
		try {
			localStorage.setItem(WARNING_STORAGE_KEY, '1');
		} catch {}
	}

	function resetForm() {
		url = '';
		probeResult = null;
		probeError = null;
		downloadError = null;
		downloadDone = false;
		destRelative = '';
		logs = [];
		artist = '';
		album = '';
		year = '';
		downloadMode = 'single';
	}

	function closeModal() {
		if (downloading) return;
		open = false;
	}

	const previewPath = $derived.by(() => {
		const a = (artist || 'Artist').trim();
		const alb = (album || 'Album').trim();
		const y = year.trim();
		const folder = folderStyle === 'year_album' && /^\d{4}$/.test(y) ? `${y} - ${alb}` : alb;
		const file =
			fileTemplate === 'index_title' && downloadMode === 'playlist'
				? '01 - Track Title.flac'
				: 'Track Title.flac';
		return `/music/${a}/${folder}/${file}`;
	});

	async function probeUrl() {
		const trimmed = url.trim();
		if (!trimmed) return;
		probing = true;
		probeError = null;
		probeResult = null;
		downloadError = null;
		downloadDone = false;
		logs = [];

		try {
			const res = await fetch('/api/ytdlp/probe', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ url: trimmed })
			});
			const data = await res.json();
			if (!res.ok) {
				probeError = data.error || 'Failed to inspect URL';
				return;
			}
			probeResult = data;
			artist = data.artist || '';
			album = data.album || '';
			year = data.year ? String(data.year) : '';
			downloadMode = data.isPlaylist ? 'playlist' : 'single';
		} catch (err: any) {
			probeError = err?.message || 'Network error while inspecting URL';
		} finally {
			probing = false;
		}
	}

	async function startDownload() {
		if (!url.trim() || downloading) return;
		downloading = true;
		downloadError = null;
		downloadDone = false;
		logs = [];

		try {
			const res = await fetch('/api/ytdlp/download', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					url: url.trim(),
					mode: downloadMode,
					artist: artist.trim() || 'Unknown Artist',
					album: album.trim() || 'Singles',
					year: year.trim(),
					folderStyle,
					fileTemplate
				})
			});

			if (!res.ok || !res.body) {
				const errData = await res.json().catch(() => ({}));
				downloadError = errData.error || `HTTP ${res.status}`;
				downloading = false;
				return;
			}

			const reader = res.body.getReader();
			const decoder = new TextDecoder();
			let buffer = '';

			while (true) {
				const { done, value } = await reader.read();
				if (done) break;
				buffer += decoder.decode(value, { stream: true });

				const parts = buffer.split('\n\n');
				buffer = parts.pop() || '';

				for (const part of parts) {
					const lines = part.split('\n');
					let eventName = 'message';
					let dataStr = '';
					for (const line of lines) {
						if (line.startsWith('event:')) eventName = line.slice(6).trim();
						else if (line.startsWith('data:')) dataStr += line.slice(5).trim();
					}
					if (!dataStr) continue;
					try {
						const payload = JSON.parse(dataStr);
						if (eventName === 'status') {
							if (payload.destRelative) destRelative = payload.destRelative;
							if (payload.message) logs = [...logs.slice(-80), payload.message];
						} else if (eventName === 'log' || eventName === 'stderr') {
							if (payload.line) logs = [...logs.slice(-80), payload.line];
						} else if (eventName === 'done') {
							downloadDone = true;
							if (payload.destRelative) destRelative = payload.destRelative;
						} else if (eventName === 'error') {
							downloadError = payload.error || 'Download failed';
						}
					} catch {}
				}
			}
		} catch (err: any) {
			downloadError = err?.message || 'Download stream interrupted';
		} finally {
			downloading = false;
		}
	}
</script>

{#if open}
	<div
		class="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
		role="dialog"
		aria-modal="true"
	>
		<div class="w-full max-w-2xl rounded-3xl border border-neutral-800 bg-neutral-900 shadow-2xl overflow-hidden flex flex-col max-h-[90vh]">
			<!-- Header -->
			<div class="px-5 py-4 border-b border-neutral-800 flex items-center justify-between gap-3 bg-neutral-950/60">
				<div class="flex items-center gap-2.5">
					<div class="w-8 h-8 rounded-xl bg-emerald-950/80 border border-emerald-500/40 flex items-center justify-center text-emerald-400">
						<Download class="w-4 h-4" />
					</div>
					<div>
						<h2 class="text-sm font-black text-white">yt-dlp FLAC Downloader</h2>
						<p class="text-[11px] text-neutral-400">Extracts lossless FLAC directly into your music folder</p>
					</div>
				</div>
				<button
					type="button"
					onclick={closeModal}
					disabled={downloading}
					class="p-1.5 rounded-xl text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer disabled:opacity-40"
				>
					<X class="w-4 h-4" />
				</button>
			</div>

			<div class="p-5 overflow-y-auto space-y-4">
				{#if !warningAccepted}
					<!-- One-Time Rights Warning -->
					<div class="rounded-2xl border border-amber-500/40 bg-amber-950/25 p-5 space-y-4">
						<div class="flex items-start gap-3">
							<AlertTriangle class="w-6 h-6 text-amber-400 shrink-0 mt-0.5" />
							<div class="space-y-1.5">
								<h3 class="text-sm font-bold text-amber-200">Rights &amp; Legal Notice (One-Time Confirmation)</h3>
								<p class="text-xs text-neutral-300 leading-relaxed">
									This tool is intended strictly for downloading audio that you own, created, or have explicit legal permission / rights to download (such as Creative Commons, public domain, or your own uploads).
								</p>
								<p class="text-xs text-neutral-400">
									By continuing, you confirm that you have the necessary rights to download any media you submit.
								</p>
							</div>
						</div>
						<div class="flex items-center justify-end gap-2 pt-2">
							<button
								type="button"
								onclick={closeModal}
								class="px-4 py-2 rounded-xl bg-neutral-800 hover:bg-neutral-700 text-xs font-semibold text-neutral-300 transition cursor-pointer"
							>
								Cancel
							</button>
							<button
								type="button"
								onclick={acceptWarning}
								class="px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-xs font-bold text-white shadow-lg shadow-emerald-600/20 transition cursor-pointer"
							>
								I Understand &amp; Confirm
							</button>
						</div>
					</div>
				{:else}
					<!-- URL Input + Probe -->
					<div class="space-y-2">
						<label class="block text-xs font-semibold text-neutral-300">Media or Playlist URL</label>
						<div class="flex gap-2">
							<input
								type="url"
								bind:value={url}
								disabled={downloading}
								onkeydown={(e) => {
									if (e.key === 'Enter') probeUrl();
								}}
								placeholder="https://..."
								class="flex-1 rounded-xl border border-neutral-700 bg-neutral-950 px-3.5 py-2 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
							/>
							<button
								type="button"
								onclick={probeUrl}
								disabled={!url.trim() || probing || downloading}
								class="flex items-center gap-1.5 rounded-xl bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 px-3.5 py-2 text-xs font-bold text-white transition cursor-pointer disabled:opacity-50"
							>
								{#if probing}
									<Loader2 class="w-3.5 h-3.5 animate-spin text-emerald-400" />
									<span>Checking...</span>
								{:else}
									<Search class="w-3.5 h-3.5 text-emerald-400" />
									<span>Inspect</span>
								{/if}
							</button>
						</div>
						{#if probeError}
							<div class="rounded-xl bg-rose-950/60 border border-rose-500/40 px-3 py-2 text-xs text-rose-300">
								{probeError}
							</div>
						{/if}
					</div>

					<!-- Playlist vs Single Choice -->
					{#if probeResult?.isPlaylist}
						<div class="rounded-2xl border border-emerald-500/30 bg-emerald-950/20 p-3.5 space-y-2.5">
							<div class="flex items-center justify-between text-xs">
								<span class="font-bold text-emerald-300 flex items-center gap-1.5">
									<ListMusic class="w-4 h-4" />
									Playlist Detected ({probeResult.entryCount} tracks)
								</span>
								<span class="text-[11px] text-neutral-400 truncate max-w-[240px]">{probeResult.title}</span>
							</div>
							<div class="grid grid-cols-2 gap-2">
								<button
									type="button"
									disabled={downloading}
									onclick={() => (downloadMode = 'single')}
									class="flex items-center justify-center gap-2 rounded-xl border px-3 py-2 text-xs font-bold transition cursor-pointer {downloadMode === 'single'
										? 'bg-emerald-600/25 border-emerald-500 text-emerald-200'
										: 'bg-neutral-950 border-neutral-800 text-neutral-400 hover:text-white'}"
								>
									<Music class="w-3.5 h-3.5" />
									<span>Single Song Only</span>
								</button>
								<button
									type="button"
									disabled={downloading}
									onclick={() => (downloadMode = 'playlist')}
									class="flex items-center justify-center gap-2 rounded-xl border px-3 py-2 text-xs font-bold transition cursor-pointer {downloadMode === 'playlist'
										? 'bg-emerald-600/25 border-emerald-500 text-emerald-200'
										: 'bg-neutral-950 border-neutral-800 text-neutral-400 hover:text-white'}"
								>
									<ListMusic class="w-3.5 h-3.5" />
									<span>Whole Playlist ({probeResult.entryCount})</span>
								</button>
							</div>
						</div>
					{/if}

					<!-- Folder & Naming Structure -->
					<div class="grid grid-cols-1 sm:grid-cols-3 gap-3">
						<div>
							<label class="block text-[11px] font-semibold text-neutral-400 mb-1">Artist</label>
							<input
								type="text"
								bind:value={artist}
								disabled={downloading}
								placeholder="Artist Name"
								class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-white focus:border-emerald-500 focus:outline-none"
							/>
						</div>
						<div>
							<label class="block text-[11px] font-semibold text-neutral-400 mb-1">Album</label>
							<input
								type="text"
								bind:value={album}
								disabled={downloading}
								placeholder="Album Name"
								class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-white focus:border-emerald-500 focus:outline-none"
							/>
						</div>
						<div>
							<label class="block text-[11px] font-semibold text-neutral-400 mb-1">Year (optional)</label>
							<input
								type="text"
								bind:value={year}
								disabled={downloading}
								placeholder="2024"
								maxlength="4"
								class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-white font-mono focus:border-emerald-500 focus:outline-none"
							/>
						</div>
					</div>

					<div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
						<div>
							<label class="block text-[11px] font-semibold text-neutral-400 mb-1">Folder Structure</label>
							<select
								bind:value={folderStyle}
								disabled={downloading}
								class="w-full rounded-xl px-3 py-2 text-xs"
							>
								<option value="year_album">Artist / Year - Album</option>
								<option value="album">Artist / Album</option>
							</select>
						</div>
						<div>
							<label class="block text-[11px] font-semibold text-neutral-400 mb-1">Filename Format</label>
							<select
								bind:value={fileTemplate}
								disabled={downloading}
								class="w-full rounded-xl px-3 py-2 text-xs"
							>
								<option value="index_title">01 - Track Title.flac</option>
								<option value="title">Track Title.flac</option>
							</select>
						</div>
					</div>

					<!-- Live Path Preview -->
					<div class="rounded-xl border border-neutral-800 bg-neutral-950/70 px-3.5 py-2.5 flex items-center gap-2 text-[11px] font-mono text-neutral-300 overflow-x-auto">
						<Folder class="w-3.5 h-3.5 text-emerald-400 shrink-0" />
						<span class="truncate">{previewPath}</span>
					</div>

					<!-- Progress Log -->
					{#if logs.length > 0}
						<div class="rounded-xl border border-neutral-800 bg-black/70 p-3 max-h-40 overflow-y-auto font-mono text-[11px] text-neutral-300 space-y-0.5">
							{#each logs as line}
								<div class="truncate">{line}</div>
							{/each}
						</div>
					{/if}

					{#if downloadError}
						<div class="rounded-xl bg-rose-950/60 border border-rose-500/40 px-3.5 py-2.5 text-xs text-rose-300">
							{downloadError}
						</div>
					{/if}

					{#if downloadDone}
						<div class="rounded-xl bg-emerald-950/50 border border-emerald-500/40 p-3.5 flex flex-wrap items-center justify-between gap-3">
							<div class="flex items-center gap-2 text-xs text-emerald-300 font-semibold">
								<CheckCircle2 class="w-4 h-4 shrink-0" />
								<span>FLAC saved to <code class="text-white">{destRelative}</code></span>
							</div>
							<a
								href="/scan"
								onclick={() => (open = false)}
								class="inline-flex items-center gap-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-500 px-3.5 py-1.5 text-xs font-bold text-white transition"
							>
								<span>Scan &amp; Import</span>
								<ArrowRight class="w-3.5 h-3.5" />
							</a>
						</div>
					{/if}

					<!-- Actions -->
					<div class="flex items-center justify-between gap-2 pt-2 border-t border-neutral-800">
						<button
							type="button"
							onclick={resetForm}
							disabled={downloading}
							class="px-3 py-2 rounded-xl text-xs font-semibold text-neutral-400 hover:text-white transition cursor-pointer disabled:opacity-40"
						>
							Reset
						</button>
						<div class="flex items-center gap-2">
							<button
								type="button"
								onclick={closeModal}
								disabled={downloading}
								class="px-4 py-2 rounded-xl bg-neutral-800 hover:bg-neutral-700 text-xs font-semibold text-neutral-300 transition cursor-pointer disabled:opacity-40"
							>
								Close
							</button>
							<button
								type="button"
								onclick={startDownload}
								disabled={!url.trim() || downloading}
								class="flex items-center gap-1.5 px-5 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-xs font-bold text-white shadow-lg shadow-emerald-600/20 transition cursor-pointer disabled:opacity-50"
							>
								{#if downloading}
									<Loader2 class="w-3.5 h-3.5 animate-spin" />
									<span>Downloading FLAC...</span>
								{:else}
									<Download class="w-3.5 h-3.5" />
									<span>Download FLAC</span>
								{/if}
							</button>
						</div>
					</div>
				{/if}
			</div>
		</div>
	</div>
{/if}
