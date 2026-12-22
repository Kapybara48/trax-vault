<script lang="ts">
	import {
		X,
		FolderInput,
		Link2,
		Sparkles,
		Loader2,
		CheckCircle2,
		AlertTriangle
	} from '@lucide/svelte';
	import MusicFolderPicker from './MusicFolderPicker.svelte';

	interface Props {
		open: boolean;
		albumId: number;
		albumTitle: string;
		currentFolderRelative?: string;
		initialMode?: 'move' | 'relink';
		selectedTrackIds?: number[];
		onClose: () => void;
		onSuccess: (message: string) => void;
	}

	let {
		open,
		albumId,
		albumTitle,
		currentFolderRelative = '',
		initialMode = 'move',
		selectedTrackIds = [],
		onClose,
		onSuccess
	}: Props = $props();

	let mode = $state<'move' | 'relink'>('move');
	let targetPath = $state('');
	let busy = $state(false);
	let error = $state<string | null>(null);
	let statusMsg = $state<string | null>(null);

	$effect(() => {
		if (open) {
			mode = initialMode;
			targetPath = currentFolderRelative || '';
			error = null;
			statusMsg = null;
		}
	});

	const isSubset = $derived(selectedTrackIds && selectedTrackIds.length > 0);

	async function submitRelocate(runMode: 'move' | 'relink' | 'auto_find') {
		if (busy) return;
		busy = true;
		error = null;
		statusMsg = null;

		try {
			const res = await fetch(`/api/albums/${albumId}/relocate`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					mode: runMode,
					targetRelativePath: targetPath,
					trackIds: isSubset ? selectedTrackIds : undefined
				})
			});
			const data = await res.json();
			if (!res.ok || data.error) {
				error = data.error || 'Operation failed';
				return;
			}

			let msg = '';
			if (runMode === 'move') {
				msg = `Moved ${data.movedCount} ${data.movedCount === 1 ? 'track' : 'tracks'} to /music/${data.newFolderRelative || ''}`;
			} else if (runMode === 'relink') {
				msg = `Relinked ${data.relinkedCount} ${data.relinkedCount === 1 ? 'track' : 'tracks'} to /music/${data.newFolderRelative || ''}${data.unmatchedCount > 0 ? ` (${data.unmatchedCount} unmatched)` : ''}`;
			} else {
				msg = `Auto-found and relinked ${data.relinkedCount} ${data.relinkedCount === 1 ? 'track' : 'tracks'}${data.detectedFolder ? ` in /music/${data.detectedFolder}` : ''}`;
			}
			statusMsg = msg;
			onSuccess(msg);
			setTimeout(() => {
				onClose();
			}, 400);
		} catch (err: any) {
			error = err?.message || 'Network error';
		} finally {
			busy = false;
		}
	}
</script>

{#if open}
	<div
		class="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
		onclick={() => !busy && onClose()}
		role="presentation"
	>
		<div
			class="w-full max-w-xl rounded-3xl border border-neutral-800 bg-neutral-900 shadow-2xl overflow-hidden flex flex-col max-h-[90vh]"
			onclick={(e) => e.stopPropagation()}
			role="dialog"
			aria-label="Move or Relocate Files"
		>
			<!-- Header -->
			<div class="px-5 py-4 border-b border-neutral-800 flex items-center justify-between gap-3">
				<div class="min-w-0">
					<h2 class="text-base font-bold text-white flex items-center gap-2">
						<FolderInput class="w-4 h-4 text-emerald-400 shrink-0" />
						<span>
							{isSubset
								? `Move / Relocate ${selectedTrackIds.length} Selected ${selectedTrackIds.length === 1 ? 'Track' : 'Tracks'}`
								: 'Move / Relocate Album Storage'}
						</span>
					</h2>
					<p class="text-xs text-neutral-400 truncate mt-0.5">{albumTitle}</p>
				</div>
				<button
					type="button"
					disabled={busy}
					onclick={onClose}
					class="p-1.5 rounded-xl text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer disabled:opacity-40"
				>
					<X class="w-4 h-4" />
				</button>
			</div>

			<!-- Mode Switcher -->
			<div class="px-5 pt-4">
				<div class="grid grid-cols-2 gap-1.5 p-1 rounded-2xl bg-neutral-950 border border-neutral-800">
					<button
						type="button"
						disabled={busy}
						onclick={() => {
							mode = 'move';
							error = null;
						}}
						class="flex items-center justify-center gap-1.5 py-2 px-3 rounded-xl text-xs font-semibold transition cursor-pointer {mode === 'move'
							? 'bg-emerald-600 text-white shadow-sm'
							: 'text-neutral-400 hover:text-white'}"
					>
						<FolderInput class="w-3.5 h-3.5" />
						<span>Move Files on Disk</span>
					</button>
					<button
						type="button"
						disabled={busy}
						onclick={() => {
							mode = 'relink';
							error = null;
						}}
						class="flex items-center justify-center gap-1.5 py-2 px-3 rounded-xl text-xs font-semibold transition cursor-pointer {mode === 'relink'
							? 'bg-emerald-600 text-white shadow-sm'
							: 'text-neutral-400 hover:text-white'}"
					>
						<Link2 class="w-3.5 h-3.5" />
						<span>Point to Moved Folder</span>
					</button>
				</div>

				<p class="mt-2.5 text-[11px] text-neutral-400 leading-relaxed">
					{#if mode === 'move'}
						Physically moves your audio files, companion <code class="text-neutral-300">.lrc</code> lyrics, and covers into the chosen folder inside <code class="text-neutral-300">/music</code> while keeping all play counts, playlists, and likes intact.
					{:else}
						Already moved or renamed this folder outside Trax Vault? Point Trax Vault to the new folder below — or click <strong>Auto-Find</strong> to scan <code class="text-neutral-300">/music</code> automatically.
					{/if}
				</p>

				{#if currentFolderRelative}
					<div class="mt-2 px-3 py-1.5 rounded-xl bg-neutral-950/70 border border-neutral-800/80 text-[11px] text-neutral-400 flex items-center gap-1.5 truncate">
						<span class="text-neutral-500 shrink-0">Current:</span>
						<code class="text-neutral-200 font-mono truncate">/music/{currentFolderRelative}</code>
					</div>
				{/if}
			</div>

			<!-- Folder Picker Body -->
			<div class="px-5 py-3 overflow-y-auto flex-1 space-y-3">
				{#if mode === 'relink'}
					<button
						type="button"
						disabled={busy}
						onclick={() => submitRelocate('auto_find')}
						class="w-full flex items-center justify-center gap-2 py-2.5 px-4 rounded-2xl bg-amber-500/15 hover:bg-amber-500/25 border border-amber-500/40 text-amber-200 text-xs font-bold transition cursor-pointer disabled:opacity-50"
					>
						{#if busy}
							<Loader2 class="w-4 h-4 animate-spin" />
							<span>Searching /music...</span>
						{:else}
							<Sparkles class="w-4 h-4 text-amber-300" />
							<span>Auto-Find Moved Files in /music</span>
						{/if}
					</button>
				{/if}

				<MusicFolderPicker bind:selectedPath={targetPath} disabled={busy} />

				{#if error}
					<div class="flex items-start gap-2 rounded-xl border border-rose-800/70 bg-rose-950/50 px-3 py-2 text-xs text-rose-200">
						<AlertTriangle class="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
						<span>{error}</span>
					</div>
				{/if}

				{#if statusMsg}
					<div class="flex items-start gap-2 rounded-xl border border-emerald-700/70 bg-emerald-950/50 px-3 py-2 text-xs text-emerald-200">
						<CheckCircle2 class="w-4 h-4 text-emerald-400 shrink-0 mt-0.5" />
						<span>{statusMsg}</span>
					</div>
				{/if}
			</div>

			<!-- Footer -->
			<div class="px-5 py-3.5 border-t border-neutral-800 bg-neutral-950/50 flex items-center justify-between gap-3">
				<div class="text-[11px] font-mono text-neutral-400 truncate">
					Target: <span class="text-emerald-300">/music/{targetPath}</span>
				</div>
				<div class="flex items-center gap-2 shrink-0">
					<button
						type="button"
						disabled={busy}
						onclick={onClose}
						class="px-3.5 py-2 rounded-xl border border-neutral-700 bg-neutral-800 hover:bg-neutral-700 text-xs font-semibold text-neutral-200 transition cursor-pointer disabled:opacity-40"
					>
						Cancel
					</button>
					<button
						type="button"
						disabled={busy}
						onclick={() => submitRelocate(mode)}
						class="flex items-center gap-1.5 px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-xs font-bold text-white shadow-md shadow-emerald-950/40 transition cursor-pointer disabled:opacity-50"
					>
						{#if busy}
							<Loader2 class="w-3.5 h-3.5 animate-spin" />
							<span>{mode === 'move' ? 'Moving...' : 'Relinking...'}</span>
						{:else if mode === 'move'}
							<FolderInput class="w-3.5 h-3.5" />
							<span>Move Here</span>
						{:else}
							<Link2 class="w-3.5 h-3.5" />
							<span>Relink to Folder</span>
						{/if}
					</button>
				</div>
			</div>
		</div>
	</div>
{/if}
