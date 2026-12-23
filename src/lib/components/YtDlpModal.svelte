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
		ArrowRight,
		RotateCcw
	} from '@lucide/svelte';
	import MusicFolderPicker from '$lib/components/MusicFolderPicker.svelte';
	import CustomSelect from '$lib/components/CustomSelect.svelte';

	interface Props {
		open: boolean;
		initialUrl?: string;
	}

	let { open = $bindable(false), initialUrl = '' }: Props = $props();

	const WARNING_STORAGE_KEY = 'traxvault_ytdlp_warning_accepted';
	const FILE_PATTERN_KEY = 'traxvault_ytdlp_file_pattern';

	const FILE_PRESETS = [
		{ value: '{index} - {title}', label: '01 - Track Title.flac' },
		{ value: '{index}. {title}', label: '01. Track Title.flac' },
		{ value: '{index}-{title}', label: '01-Track Title.flac' },
		{ value: '{title}', label: 'Track Title.flac' },
		{ value: '{artist} - {title}', label: 'Artist - Track Title.flac' },
		{ value: 'custom', label: 'Custom pattern...' }
	];

	let warningAccepted = $state(false);
	let url = $state('');
	let probing = $state(false);
	let probeError = $state<string | null>(null);
	let probeResult = $state<{
		isPlaylist: boolean;
		hasListParam: boolean;
		title: string;
		entryCount: number;
		entries: Array<{ title: string; duration: number | null }>;
	} | null>(null);

	let downloadMode = $state<'single' | 'playlist'>('single');
	let modalMode = $state<'single_or_playlist' | 'batch_singles'>('single_or_playlist');
	let targetFolder = $state('');
	let filePattern = $state('{index} - {title}');
	let filePresetSelect = $state('{index} - {title}');

	let downloading = $state(false);
	let downloadError = $state<string | null>(null);
	let downloadDone = $state(false);
	let destRelative = $state('');
	let logs = $state<string[]>([]);

	// Batch Singles State
	interface BatchQueueItem {
		url: string;
		status: 'queued' | 'downloading' | 'done' | 'error';
		title?: string;
		artist?: string;
		destRelative?: string;
		error?: string;
	}
	let batchUrlsText = $state('');
	let batchDestMode = $state<'auto_artist_singles' | 'custom_folder'>('auto_artist_singles');
	let batchArtistOverride = $state('');
	let batchTargetFolder = $state('');
	let batchQueue = $state<BatchQueueItem[]>([]);
	let batchRunning = $state(false);
	let batchStopRequested = $state(false);

	const parsedBatchUrls = $derived.by(() => {
		const lines = batchUrlsText
			.split(/\r?\n/)
			.map((l) => l.trim())
			.filter((l) => /^https?:\/\//i.test(l));
		return Array.from(new Set(lines)).slice(0, 50);
	});

	const batchPendingCount = $derived(
		batchQueue.filter((q) => q.status === 'queued' || q.status === 'error').length
	);
	const batchHasDone = $derived(batchQueue.some((q) => q.status === 'done'));

	async function startBatchSingles() {
		const urls = parsedBatchUrls;
		if (urls.length === 0 || batchRunning) return;
		batchRunning = true;
		batchStopRequested = false;

		// Preserve already-completed items so re-running resumes where it left off
		const prevByUrl = new Map(batchQueue.map((item) => [item.url, item]));
		batchQueue = urls.map((u) => {
			const existing = prevByUrl.get(u);
			if (existing && existing.status === 'done') return existing;
			return { url: u, status: 'queued' };
		});

		for (let i = 0; i < batchQueue.length; i++) {
			if (batchStopRequested) break;
			if (batchQueue[i].status === 'done') continue;
			batchQueue[i] = { ...batchQueue[i], status: 'downloading', error: undefined };
			try {
				const res = await fetch('/api/ytdlp/batch-single', {
					method: 'POST',
					headers: { 'Content-Type': 'application/json' },
					body: JSON.stringify({
						url: batchQueue[i].url,
						artistOverride: batchDestMode === 'auto_artist_singles' ? batchArtistOverride.trim() : '',
						targetFolder: batchDestMode === 'custom_folder' ? batchTargetFolder : ''
					})
				});
				const data = await res.json();
				if (!res.ok) {
					batchQueue[i] = {
						...batchQueue[i],
						status: 'error',
						error: data.error || 'Download failed'
					};
				} else {
					batchQueue[i] = {
						...batchQueue[i],
						status: 'done',
						title: data.title,
						artist: data.artist,
						destRelative: data.destRelative
					};
				}
			} catch (err: any) {
				batchQueue[i] = {
					...batchQueue[i],
					status: 'error',
					error: err?.message || 'Network error'
				};
			}
		}

		batchRunning = false;
	}

	function resetBatchForm() {
		if (batchRunning) return;
		batchUrlsText = '';
		batchQueue = [];
		batchStopRequested = false;
	}

	$effect(() => {
		if (open && typeof localStorage !== 'undefined') {
			warningAccepted = localStorage.getItem(WARNING_STORAGE_KEY) === '1';
			const savedFile = localStorage.getItem(FILE_PATTERN_KEY);
			if (savedFile) {
				filePattern = savedFile;
				filePresetSelect = FILE_PRESETS.some((p) => p.value === savedFile) ? savedFile : 'custom';
			}
			if (initialUrl && initialUrl.trim() && !url.trim()) {
				url = initialUrl.trim();
			}
		}
	});

	function persistFilePattern() {
		try {
			localStorage.setItem(FILE_PATTERN_KEY, filePattern);
		} catch {}
	}

	function handleFilePresetChange(val: string) {
		filePresetSelect = val;
		if (val !== 'custom') {
			filePattern = val;
			persistFilePattern();
		}
	}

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
		downloadMode = 'single';
	}

	function closeModal() {
		if (downloading || batchRunning) return;
		open = false;
	}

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
					targetFolder,
					filePattern: filePattern.trim() || '{index} - {title}'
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
							if (payload.destRelative !== undefined) destRelative = payload.destRelative;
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
						<h2 class="text-sm font-black text-white">yt-dlp Audio Downloader (FLAC)</h2>
						<p class="text-[11px] text-neutral-400">Audio-only extraction directly into your selected folder</p>
					</div>
				</div>
				<button
					type="button"
					onclick={closeModal}
					disabled={downloading || batchRunning}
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
					<!-- Mode Switcher: Single/Playlist vs Batch Singles -->
					<div class="flex items-center gap-1.5 p-1 rounded-xl bg-neutral-950 border border-neutral-800">
						<button
							type="button"
							disabled={downloading || batchRunning}
							onclick={() => (modalMode = 'single_or_playlist')}
							class="flex-1 flex items-center justify-center gap-1.5 py-1.5 px-3 rounded-lg text-xs font-bold transition cursor-pointer disabled:opacity-50 {modalMode === 'single_or_playlist'
								? 'bg-emerald-600 text-white shadow-sm'
								: 'text-neutral-400 hover:text-white'}"
						>
							<Music class="w-3.5 h-3.5" />
							<span>Single / Playlist</span>
						</button>
						<button
							type="button"
							disabled={downloading || batchRunning}
							onclick={() => (modalMode = 'batch_singles')}
							class="flex-1 flex items-center justify-center gap-1.5 py-1.5 px-3 rounded-lg text-xs font-bold transition cursor-pointer disabled:opacity-50 {modalMode === 'batch_singles'
								? 'bg-emerald-600 text-white shadow-sm'
								: 'text-neutral-400 hover:text-white'}"
						>
							<ListMusic class="w-3.5 h-3.5" />
							<span>Batch Singles (Multi-URL)</span>
						</button>
					</div>

					{#if modalMode === 'batch_singles'}
						<!-- BATCH SINGLES MODE -->
						<div class="space-y-4">
							<div class="space-y-1.5">
								<div class="flex items-center justify-between">
									<label class="block text-xs font-semibold text-neutral-300">
										Paste Single URLs (one per line, up to 50)
									</label>
									<span class="text-[11px] font-semibold text-emerald-400">
										{parsedBatchUrls.length} valid URL{parsedBatchUrls.length === 1 ? '' : 's'}
									</span>
								</div>
								<textarea
									rows="5"
									bind:value={batchUrlsText}
									disabled={batchRunning}
									placeholder={"https://...\nhttps://...\nhttps://..."}
									class="w-full rounded-xl border border-neutral-700 bg-neutral-950 p-3 text-xs font-mono text-white placeholder-neutral-600 focus:border-emerald-500 focus:outline-none disabled:opacity-50"
								></textarea>
							</div>

							<!-- Destination Routing -->
							<div class="space-y-2.5 rounded-2xl border border-neutral-800 bg-neutral-950/60 p-3.5">
								<div class="text-xs font-semibold text-neutral-300">Destination Folder</div>
								<div class="grid grid-cols-1 sm:grid-cols-2 gap-2">
									<button
										type="button"
										disabled={batchRunning}
										onclick={() => (batchDestMode = 'auto_artist_singles')}
										class="p-2.5 rounded-xl border text-left transition cursor-pointer disabled:opacity-50 {batchDestMode === 'auto_artist_singles'
											? 'bg-emerald-950/50 border-emerald-500 text-white'
											: 'bg-neutral-900 border-neutral-800 text-neutral-400 hover:text-white'}"
									>
										<div class="text-xs font-bold">Auto: Artist / Singles</div>
										<div class="text-[10px] text-neutral-400 mt-0.5">Routes each song to /music/&lt;Artist&gt;/Singles/</div>
									</button>
									<button
										type="button"
										disabled={batchRunning}
										onclick={() => (batchDestMode = 'custom_folder')}
										class="p-2.5 rounded-xl border text-left transition cursor-pointer disabled:opacity-50 {batchDestMode === 'custom_folder'
											? 'bg-emerald-950/50 border-emerald-500 text-white'
											: 'bg-neutral-900 border-neutral-800 text-neutral-400 hover:text-white'}"
									>
										<div class="text-xs font-bold">Pick Specific Folder</div>
										<div class="text-[10px] text-neutral-400 mt-0.5">Save all URLs into one chosen folder</div>
									</button>
								</div>

								{#if batchDestMode === 'auto_artist_singles'}
									<div class="pt-1">
										<label class="block text-[11px] font-semibold text-neutral-400 mb-1">
											Artist Override <span class="font-normal text-neutral-500">(optional — leave blank to auto-detect per URL)</span>
										</label>
										<input
											type="text"
											bind:value={batchArtistOverride}
											disabled={batchRunning}
											placeholder="e.g. Daft Punk (saves all into Daft Punk/Singles)"
											class="w-full rounded-xl border border-neutral-700 bg-neutral-900 px-3 py-2 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none disabled:opacity-50"
										/>
									</div>
								{:else}
									<div class="pt-1">
										<MusicFolderPicker bind:selectedPath={batchTargetFolder} disabled={batchRunning} />
									</div>
								{/if}
							</div>

							<!-- Live Queue Progress -->
							{#if batchQueue.length > 0}
								{@const doneCount = batchQueue.filter((q) => q.status === 'done').length}
								{@const errCount = batchQueue.filter((q) => q.status === 'error').length}
								<div class="rounded-2xl border border-neutral-800 bg-neutral-950/70 p-3.5 space-y-2.5">
									<div class="flex items-center justify-between text-xs">
										<span class="font-bold text-white">
											Queue Progress: {doneCount + errCount} / {batchQueue.length}
										</span>
										<span class="text-[11px] text-neutral-400">
											{doneCount} saved{#if errCount > 0} • <span class="text-rose-400">{errCount} failed</span>{/if}
										</span>
									</div>
									<div class="max-h-48 overflow-y-auto space-y-1.5 pr-1">
										{#each batchQueue as item, idx}
											<div class="flex items-center justify-between gap-2 px-2.5 py-1.5 rounded-lg bg-neutral-900/90 border border-neutral-800/80 text-[11px]">
												<div class="min-w-0 flex-1">
													<div class="truncate font-medium text-neutral-200">
														{idx + 1}. {item.title || item.url}
													</div>
													{#if item.destRelative}
														<div class="truncate text-[10px] text-emerald-400/90 font-mono">
															→ {item.destRelative}
														</div>
													{:else if item.error}
														<div class="truncate text-[10px] text-rose-400">
															{item.error}
														</div>
													{/if}
												</div>
												<span class="shrink-0 font-bold uppercase text-[10px] px-2 py-0.5 rounded {item.status === 'done'
													? 'bg-emerald-950 text-emerald-300 border border-emerald-700/50'
													: item.status === 'downloading'
														? 'bg-amber-950 text-amber-300 border border-amber-700/50'
														: item.status === 'error'
															? 'bg-rose-950 text-rose-300 border border-rose-700/50'
															: 'bg-neutral-800 text-neutral-400'}">
													{item.status === 'downloading' ? 'Downloading...' : item.status}
												</span>
											</div>
										{/each}
									</div>

									{#if !batchRunning && doneCount > 0}
										<div class="flex items-center justify-between gap-2 pt-2 border-t border-neutral-800">
											<span class="text-xs text-emerald-300 font-semibold flex items-center gap-1.5">
												<CheckCircle2 class="w-4 h-4" />
												Downloaded {doneCount} FLAC single{doneCount === 1 ? '' : 's'}!
											</span>
											<div class="flex items-center gap-2">
												<a
													href="/tagger"
													onclick={() => (open = false)}
													class="inline-flex items-center gap-1 px-3 py-1 rounded-lg bg-neutral-800 hover:bg-neutral-700 text-xs font-semibold text-neutral-200 transition"
												>
													<span>Tag in Tagger</span>
													<ArrowRight class="w-3 h-3" />
												</a>
												<a
													href="/scan"
													onclick={() => (open = false)}
													class="inline-flex items-center gap-1 px-3 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-xs font-semibold text-white transition"
												>
													<span>Open Scanner</span>
													<ArrowRight class="w-3 h-3" />
												</a>
											</div>
										</div>
									{/if}
								</div>
							{/if}

							<!-- Batch Actions -->
							<div class="flex items-center justify-between gap-2 pt-2 border-t border-neutral-800">
								<button
									type="button"
									onclick={resetBatchForm}
									disabled={batchRunning}
									class="px-3 py-2 rounded-xl text-xs font-semibold text-neutral-400 hover:text-white transition cursor-pointer disabled:opacity-40"
								>
									Clear
								</button>
								<div class="flex items-center gap-2">
									{#if batchRunning}
										<button
											type="button"
											onclick={() => (batchStopRequested = true)}
											class="px-4 py-2 rounded-xl bg-rose-900/70 hover:bg-rose-800 text-xs font-bold text-rose-100 transition cursor-pointer"
										>
											Stop After Current
										</button>
									{:else}
										<button
											type="button"
											onclick={closeModal}
											class="px-4 py-2 rounded-xl bg-neutral-800 hover:bg-neutral-700 text-xs font-semibold text-neutral-300 transition cursor-pointer"
										>
											Close
										</button>
									{/if}
									<button
										type="button"
										onclick={startBatchSingles}
										disabled={parsedBatchUrls.length === 0 || batchRunning}
										class="flex items-center gap-1.5 px-5 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-xs font-bold text-white shadow-lg shadow-emerald-600/20 transition cursor-pointer disabled:opacity-50"
									>
										{#if batchRunning}
											<Loader2 class="w-3.5 h-3.5 animate-spin" />
											<span>Downloading...</span>
										{:else if batchHasDone && batchPendingCount > 0}
											<RotateCcw class="w-3.5 h-3.5" />
											<span>Resume Remaining ({batchPendingCount})</span>
										{:else}
											<Download class="w-3.5 h-3.5" />
											<span>Download All ({parsedBatchUrls.length})</span>
										{/if}
									</button>
								</div>
							</div>
						</div>
					{:else}
					<!-- URL Input + Probe -->
					<div class="space-y-2">
						<label class="block text-xs font-semibold text-neutral-300">Audio / Playlist URL</label>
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

					<!-- Interactive Music Folder Explorer -->
					<div class="space-y-1.5">
						<label class="block text-xs font-semibold text-neutral-300">Choose or Create Destination Folder</label>
						<MusicFolderPicker bind:selectedPath={targetFolder} disabled={downloading} />
					</div>

					<!-- Filename Pattern -->
					<div class="space-y-1.5">
						<label class="block text-[11px] font-semibold text-neutral-400">Filename Pattern</label>
						<div class="flex flex-col sm:flex-row gap-2">
							<CustomSelect
								value={filePresetSelect}
								onchange={(val) => handleFilePresetChange(String(val))}
								disabled={downloading}
								class="sm:w-56"
								options={FILE_PRESETS}
							/>
							{#if filePresetSelect === 'custom'}
								<input
									type="text"
									bind:value={filePattern}
									oninput={persistFilePattern}
									disabled={downloading}
									placeholder={'{index} - {title}'}
									class="flex-1 rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs font-mono text-emerald-300 focus:border-emerald-500 focus:outline-none"
								/>
							{/if}
						</div>
						{#if filePresetSelect === 'custom'}
							<div class="flex flex-wrap gap-1">
								{#each ['{index}', '{title}', '{artist}', '{album}', '{year}'] as token}
									<button
										type="button"
										disabled={downloading}
										onclick={() => {
											filePattern += token;
											persistFilePattern();
										}}
										class="rounded-md bg-neutral-800 hover:bg-neutral-700 px-1.5 py-0.5 text-[10px] font-mono text-neutral-300 cursor-pointer"
									>
										+{token}
									</button>
								{/each}
							</div>
						{/if}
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
						<div class="rounded-xl bg-rose-950/60 border border-rose-500/40 px-3.5 py-2.5 flex flex-wrap items-center justify-between gap-2 text-xs text-rose-300">
							<span class="flex-1 min-w-0">{downloadError}</span>
							{#if !downloading}
								<button
									type="button"
									onclick={startDownload}
									class="inline-flex items-center gap-1.5 shrink-0 rounded-lg bg-rose-600/80 hover:bg-rose-500 px-3 py-1 text-xs font-bold text-white transition cursor-pointer"
								>
									<RotateCcw class="w-3 h-3" />
									<span>Resume</span>
								</button>
							{/if}
						</div>
					{/if}

					{#if downloadDone}
						<div class="rounded-xl bg-emerald-950/50 border border-emerald-500/40 p-3.5 flex flex-wrap items-center justify-between gap-3">
							<div class="flex items-center gap-2 text-xs text-emerald-300 font-semibold">
								<CheckCircle2 class="w-4 h-4 shrink-0" />
								<span>FLAC saved to <code class="text-white">/music{destRelative ? `/${destRelative}` : ''}</code></span>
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
									<span>Downloading Audio...</span>
								{:else if downloadError}
									<RotateCcw class="w-3.5 h-3.5" />
									<span>Resume Download</span>
								{:else}
									<Download class="w-3.5 h-3.5" />
									<span>Download FLAC</span>
								{/if}
							</button>
						</div>
					</div>
					{/if}
				{/if}
			</div>
		</div>
	</div>
{/if}
