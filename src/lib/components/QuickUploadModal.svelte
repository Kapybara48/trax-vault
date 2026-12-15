<script lang="ts">
	import {
		X,
		Upload,
		Folder,
		FileAudio,
		Loader2,
		CheckCircle2,
		ArrowRight,
		Trash2
	} from '@lucide/svelte';

	interface Props {
		open: boolean;
	}

	let { open = $bindable(false) }: Props = $props();

	let artist = $state('');
	let album = $state('');
	let year = $state('');
	let folderStyle = $state<'year_album' | 'album'>('year_album');
	let files = $state<File[]>([]);
	let isDragOver = $state(false);
	let uploading = $state(false);
	let error = $state<string | null>(null);
	let result = $state<{ savedCount: number; destRelative: string } | null>(null);

	let fileInputEl = $state<HTMLInputElement | null>(null);

	const previewPath = $derived.by(() => {
		const a = (artist || 'Artist').trim();
		const alb = (album || 'Album').trim();
		const y = year.trim();
		const folder = folderStyle === 'year_album' && /^\d{4}$/.test(y) ? `${y} - ${alb}` : alb;
		return `/music/${a}/${folder}/`;
	});

	function addFiles(fileList: FileList | null) {
		if (!fileList) return;
		const next = [...files];
		for (const f of Array.from(fileList)) {
			if (!next.some((x) => x.name === f.name && x.size === f.size)) {
				next.push(f);
			}
		}
		files = next;
		result = null;
		error = null;
	}

	function removeFile(idx: number) {
		files = files.filter((_, i) => i !== idx);
	}

	function closeModal() {
		if (uploading) return;
		open = false;
	}

	async function startUpload() {
		if (files.length === 0 || uploading) return;
		uploading = true;
		error = null;
		result = null;

		try {
			const formData = new FormData();
			formData.append('artist', artist.trim() || 'Unknown Artist');
			formData.append('album', album.trim() || 'Uploads');
			formData.append('year', year.trim());
			formData.append('folderStyle', folderStyle);
			for (const f of files) {
				formData.append('files', f);
			}

			const res = await fetch('/api/library/quick-upload', {
				method: 'POST',
				body: formData
			});
			const data = await res.json();
			if (!res.ok) {
				error = data.error || 'Upload failed';
				return;
			}
			result = { savedCount: data.savedCount, destRelative: data.destRelative };
			files = [];
		} catch (err: any) {
			error = err?.message || 'Upload error';
		} finally {
			uploading = false;
		}
	}
</script>

{#if open}
	<div
		class="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
		role="dialog"
		aria-modal="true"
	>
		<div class="w-full max-w-xl rounded-3xl border border-neutral-800 bg-neutral-900 shadow-2xl overflow-hidden flex flex-col max-h-[90vh]">
			<div class="px-5 py-4 border-b border-neutral-800 flex items-center justify-between gap-3 bg-neutral-950/60">
				<div class="flex items-center gap-2.5">
					<div class="w-8 h-8 rounded-xl bg-emerald-950/80 border border-emerald-500/40 flex items-center justify-center text-emerald-400">
						<Upload class="w-4 h-4" />
					</div>
					<div>
						<h2 class="text-sm font-black text-white">Upload Songs</h2>
						<p class="text-[11px] text-neutral-400">Drop audio &amp; lyrics files directly into your music library</p>
					</div>
				</div>
				<button
					type="button"
					onclick={closeModal}
					disabled={uploading}
					class="p-1.5 rounded-xl text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer disabled:opacity-40"
				>
					<X class="w-4 h-4" />
				</button>
			</div>

			<div class="p-5 overflow-y-auto space-y-4">
				<div class="grid grid-cols-1 sm:grid-cols-3 gap-3">
					<div>
						<label class="block text-[11px] font-semibold text-neutral-400 mb-1">Artist</label>
						<input
							type="text"
							bind:value={artist}
							disabled={uploading}
							placeholder="Artist Name"
							class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-white focus:border-emerald-500 focus:outline-none"
						/>
					</div>
					<div>
						<label class="block text-[11px] font-semibold text-neutral-400 mb-1">Album</label>
						<input
							type="text"
							bind:value={album}
							disabled={uploading}
							placeholder="Album Name"
							class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-white focus:border-emerald-500 focus:outline-none"
						/>
					</div>
					<div>
						<label class="block text-[11px] font-semibold text-neutral-400 mb-1">Year (optional)</label>
						<input
							type="text"
							bind:value={year}
							disabled={uploading}
							placeholder="2024"
							maxlength="4"
							class="w-full rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-white font-mono focus:border-emerald-500 focus:outline-none"
						/>
					</div>
				</div>

				<div class="flex items-center justify-between gap-3">
					<div class="flex-1 rounded-xl border border-neutral-800 bg-neutral-950/70 px-3 py-2 flex items-center gap-2 text-[11px] font-mono text-neutral-300 overflow-x-auto">
						<Folder class="w-3.5 h-3.5 text-emerald-400 shrink-0" />
						<span class="truncate">{previewPath}</span>
					</div>
					<select
						bind:value={folderStyle}
						disabled={uploading}
						class="rounded-xl px-3 py-2 text-xs shrink-0"
					>
						<option value="year_album">Year - Album</option>
						<option value="album">Album Only</option>
					</select>
				</div>

				<!-- Drag & Drop Zone -->
				<div
					role="button"
					tabindex="0"
					onclick={() => fileInputEl?.click()}
					onkeydown={(e) => {
						if (e.key === 'Enter' || e.key === ' ') fileInputEl?.click();
					}}
					ondragover={(e) => {
						e.preventDefault();
						isDragOver = true;
					}}
					ondragleave={() => (isDragOver = false)}
					ondrop={(e) => {
						e.preventDefault();
						isDragOver = false;
						addFiles(e.dataTransfer?.files || null);
					}}
					class="rounded-2xl border-2 border-dashed p-6 text-center transition cursor-pointer {isDragOver
						? 'border-emerald-400 bg-emerald-950/30'
						: 'border-neutral-700 bg-neutral-950/50 hover:border-neutral-600'}"
				>
					<Upload class="w-7 h-7 text-emerald-400 mx-auto mb-2" />
					<div class="text-xs font-bold text-white">Drop audio, cover, or .lrc files here</div>
					<div class="text-[11px] text-neutral-400 mt-0.5">or click to browse (.flac, .mp3, .m4a, .wav, .ogg, .lrc)</div>
					<input
						bind:this={fileInputEl}
						type="file"
						multiple
						accept=".flac,.mp3,.m4a,.wav,.ogg,.opus,.aac,.alac,.aiff,.lrc,.txt,.jpg,.jpeg,.png,.webp"
						class="hidden"
						onchange={(e) => addFiles(e.currentTarget.files)}
					/>
				</div>

				{#if files.length > 0}
					<div class="rounded-xl border border-neutral-800 bg-neutral-950/60 divide-y divide-neutral-800/70 max-h-40 overflow-y-auto">
						{#each files as file, idx}
							<div class="px-3 py-2 flex items-center justify-between gap-2 text-xs">
								<div class="flex items-center gap-2 min-w-0">
									<FileAudio class="w-3.5 h-3.5 text-emerald-400 shrink-0" />
									<span class="truncate text-neutral-200">{file.name}</span>
								</div>
								<div class="flex items-center gap-2 shrink-0">
									<span class="text-[10px] font-mono text-neutral-500">{(file.size / 1024 / 1024).toFixed(1)} MB</span>
									<button
										type="button"
										onclick={() => removeFile(idx)}
										class="text-neutral-500 hover:text-rose-400 transition cursor-pointer"
									>
										<Trash2 class="w-3.5 h-3.5" />
									</button>
								</div>
							</div>
						{/each}
					</div>
				{/if}

				{#if error}
					<div class="rounded-xl bg-rose-950/60 border border-rose-500/40 px-3.5 py-2 text-xs text-rose-300">
						{error}
					</div>
				{/if}

				{#if result}
					<div class="rounded-xl bg-emerald-950/50 border border-emerald-500/40 p-3.5 flex flex-wrap items-center justify-between gap-3">
						<div class="flex items-center gap-2 text-xs text-emerald-300 font-semibold">
							<CheckCircle2 class="w-4 h-4 shrink-0" />
							<span>Uploaded {result.savedCount} file(s) to <code class="text-white">{result.destRelative}</code></span>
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

				<div class="flex items-center justify-end gap-2 pt-2 border-t border-neutral-800">
					<button
						type="button"
						onclick={closeModal}
						disabled={uploading}
						class="px-4 py-2 rounded-xl bg-neutral-800 hover:bg-neutral-700 text-xs font-semibold text-neutral-300 transition cursor-pointer"
					>
						Close
					</button>
					<button
						type="button"
						onclick={startUpload}
						disabled={files.length === 0 || uploading}
						class="flex items-center gap-1.5 px-5 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-xs font-bold text-white shadow-lg shadow-emerald-600/20 transition cursor-pointer disabled:opacity-50"
					>
						{#if uploading}
							<Loader2 class="w-3.5 h-3.5 animate-spin" />
							<span>Uploading...</span>
						{:else}
							<Upload class="w-3.5 h-3.5" />
							<span>Upload ({files.length})</span>
						{/if}
					</button>
				</div>
			</div>
		</div>
	</div>
{/if}
