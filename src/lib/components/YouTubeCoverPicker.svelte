<script lang="ts">
	import { Video, Loader2, X, Crop } from '@lucide/svelte';

	interface Props {
		onFetched: (file: File) => void;
		disabled?: boolean;
	}

	let { onFetched, disabled = false }: Props = $props();

	let expanded = $state(false);
	let ytUrl = $state('');
	let fetching = $state(false);
	let error = $state<string | null>(null);

	async function fetchThumbnail() {
		const trimmed = ytUrl.trim();
		if (!trimmed || fetching) return;

		fetching = true;
		error = null;

		try {
			const res = await fetch('/api/library/cover/youtube', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ url: trimmed })
			});

			if (!res.ok) {
				const errData = await res.json().catch(() => ({}));
				error = errData.error || 'Failed to fetch YouTube thumbnail';
				return;
			}

			const videoId = res.headers.get('X-YouTube-Video-Id') || 'thumbnail';
			const blob = await res.blob();
			const file = new File([blob], `youtube-${videoId}.jpg`, { type: 'image/jpeg' });

			ytUrl = '';
			expanded = false;
			onFetched(file);
		} catch (err: any) {
			error = err?.message || 'Network error fetching thumbnail';
		} finally {
			fetching = false;
		}
	}
</script>

<div class="inline-flex flex-col">
	<button
		type="button"
		disabled={disabled || fetching}
		onclick={() => {
			expanded = !expanded;
			error = null;
		}}
		class="flex items-center gap-1.5 px-3 py-2 rounded-xl bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 text-xs font-semibold text-neutral-200 cursor-pointer transition disabled:opacity-50 shrink-0"
		title="Fetch YouTube video thumbnail (maxresdefault.jpg) and crop as cover art"
	>
		<Video class="h-3.5 w-3.5 text-rose-400" />
		<span>YouTube</span>
	</button>
</div>

{#if expanded}
	<div class="mt-2 rounded-xl border border-neutral-800 bg-neutral-950/90 p-2.5 space-y-2 w-full">
		<div class="flex items-center gap-2">
			<input
				type="text"
				bind:value={ytUrl}
				disabled={fetching}
				onkeydown={(e) => {
					if (e.key === 'Enter') {
						e.preventDefault();
						fetchThumbnail();
					}
				}}
				placeholder="Paste YouTube video URL or ID (e.g. https://youtu.be/...)"
				class="flex-1 min-w-0 rounded-lg border border-neutral-700 bg-neutral-900 px-3 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
			/>
			<button
				type="button"
				onclick={fetchThumbnail}
				disabled={!ytUrl.trim() || fetching}
				class="inline-flex items-center gap-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 px-3 py-1.5 text-xs font-bold text-white transition cursor-pointer disabled:opacity-50 shrink-0"
			>
				{#if fetching}
					<Loader2 class="h-3.5 w-3.5 animate-spin" />
					<span>Fetching...</span>
				{:else}
					<Crop class="h-3.5 w-3.5" />
					<span>Fetch &amp; Crop</span>
				{/if}
			</button>
			<button
				type="button"
				onclick={() => {
					expanded = false;
					error = null;
				}}
				class="p-1.5 rounded-lg text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer shrink-0"
				title="Close"
			>
				<X class="h-3.5 w-3.5" />
			</button>
		</div>
		{#if error}
			<p class="text-[11px] text-rose-400">{error}</p>
		{/if}
	</div>
{/if}
