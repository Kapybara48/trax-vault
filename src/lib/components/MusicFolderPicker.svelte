<script lang="ts">
	import { onMount } from 'svelte';
	import {
		Folder,
		FolderPlus,
		ChevronRight,
		ArrowLeft,
		Loader2,
		Check,
		Music,
		Search,
		X
	} from '@lucide/svelte';

	interface Props {
		selectedPath: string;
		disabled?: boolean;
	}

	let { selectedPath = $bindable(''), disabled = false }: Props = $props();

	let currentPath = $state('');
	let parentPath = $state<string | null>(null);
	let folders = $state<Array<{ name: string; path: string }>>([]);
	let audioCount = $state(0);
	let loading = $state(false);
	let error = $state<string | null>(null);

	let creatingFolder = $state(false);
	let newFolderName = $state('');
	let submittingFolder = $state(false);

	let searchQuery = $state('');
	let searching = $state(false);
	let searchResults = $state<Array<{ name: string; path: string }>>([]);
	let searchTimer: ReturnType<typeof setTimeout> | null = null;

	const isSearching = $derived(searchQuery.trim().length > 0);
	const displayedFolders = $derived.by(() => {
		const q = searchQuery.trim().toLowerCase();
		if (!q) return folders;
		// While remote search is in-flight or returned results, merge local matches + remote results
		if (searchResults.length > 0) return searchResults;
		const tokens = q.split(/\s+/).filter(Boolean);
		return folders.filter((f) => tokens.every((tok) => f.path.toLowerCase().includes(tok)));
	});

	function handleSearchInput() {
		const q = searchQuery.trim();
		if (searchTimer) clearTimeout(searchTimer);
		if (!q) {
			searchResults = [];
			searching = false;
			return;
		}
		searching = true;
		searchTimer = setTimeout(async () => {
			try {
				const res = await fetch(`/api/library/folders?search=${encodeURIComponent(q)}`, {
					cache: 'no-store'
				});
				const data = await res.json();
				if (res.ok && searchQuery.trim() === q) {
					searchResults = Array.isArray(data.folders) ? data.folders : [];
				}
			} catch {
				// Fallback to local filtering already handled by displayedFolders
			} finally {
				if (searchQuery.trim() === q) searching = false;
			}
		}, 180);
	}

	function clearSearch() {
		searchQuery = '';
		searchResults = [];
		searching = false;
		if (searchTimer) clearTimeout(searchTimer);
	}

	const breadcrumbs = $derived.by(() => {
		if (!currentPath) return [] as Array<{ label: string; path: string }>;
		const parts = currentPath.split('/').filter(Boolean);
		return parts.map((label, idx) => ({
			label,
			path: parts.slice(0, idx + 1).join('/')
		}));
	});

	async function loadFolder(targetPath: string) {
		loading = true;
		error = null;
		try {
			const res = await fetch(`/api/library/folders?path=${encodeURIComponent(targetPath)}`, {
				cache: 'no-store'
			});
			const data = await res.json();
			if (!res.ok) {
				error = data.error || 'Failed to load folder';
				return;
			}
			currentPath = data.currentPath || '';
			parentPath = data.parentPath;
			folders = data.folders || [];
			audioCount = data.audioCount || 0;
			selectedPath = currentPath;
		} catch (err: any) {
			error = err?.message || 'Failed to read folders';
		} finally {
			loading = false;
		}
	}

	async function handleCreateFolder() {
		const trimmed = newFolderName.trim();
		if (!trimmed || submittingFolder) return;
		submittingFolder = true;
		error = null;
		try {
			const res = await fetch('/api/library/folders', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ parentPath: currentPath, name: trimmed })
			});
			const data = await res.json();
			if (!res.ok) {
				error = data.error || 'Failed to create folder';
				return;
			}
			newFolderName = '';
			creatingFolder = false;
			// Navigate directly into the newly created folder
			await loadFolder(data.path);
		} catch (err: any) {
			error = err?.message || 'Failed to create folder';
		} finally {
			submittingFolder = false;
		}
	}

	onMount(() => {
		loadFolder(selectedPath || '');
	});
</script>

<div class="rounded-2xl border border-neutral-800 bg-neutral-950/70 overflow-hidden">
	<!-- Top Path / Breadcrumb Bar -->
	<div class="px-3 py-2 border-b border-neutral-800 bg-neutral-900/70 flex items-center justify-between gap-2">
		<div class="flex items-center gap-1 min-w-0 overflow-x-auto text-xs">
			{#if parentPath !== null}
				<button
					type="button"
					disabled={disabled || loading}
					onclick={() => loadFolder(parentPath || '')}
					class="p-1 rounded-lg text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer shrink-0 disabled:opacity-40"
					title="Go up one folder"
				>
					<ArrowLeft class="w-3.5 h-3.5" />
				</button>
			{/if}

			<button
				type="button"
				disabled={disabled || loading}
				onclick={() => loadFolder('')}
				class="px-1.5 py-0.5 rounded-md font-mono font-bold transition cursor-pointer shrink-0 {currentPath === ''
					? 'text-emerald-400 bg-emerald-950/50'
					: 'text-neutral-300 hover:text-white hover:bg-neutral-800'}"
			>
				/music
			</button>

			{#each breadcrumbs as crumb, idx}
				<ChevronRight class="w-3 h-3 text-neutral-600 shrink-0" />
				<button
					type="button"
					disabled={disabled || loading}
					onclick={() => loadFolder(crumb.path)}
					class="px-1.5 py-0.5 rounded-md font-mono truncate max-w-[140px] transition cursor-pointer {idx === breadcrumbs.length - 1
						? 'text-emerald-400 bg-emerald-950/50 font-bold'
						: 'text-neutral-300 hover:text-white hover:bg-neutral-800'}"
					title={crumb.label}
				>
					{crumb.label}
				</button>
			{/each}
		</div>

		<button
			type="button"
			disabled={disabled}
			onclick={() => {
				creatingFolder = !creatingFolder;
				newFolderName = '';
			}}
			class="flex items-center gap-1 rounded-lg bg-emerald-600/20 hover:bg-emerald-600/30 border border-emerald-500/40 px-2.5 py-1 text-[11px] font-bold text-emerald-300 transition cursor-pointer shrink-0 disabled:opacity-40"
		>
			<FolderPlus class="w-3.5 h-3.5" />
			<span>New Folder</span>
		</button>
	</div>

	<!-- Inline New Folder Input -->
	{#if creatingFolder}
		<div class="px-3 py-2 border-b border-neutral-800 bg-neutral-900/50 flex items-center gap-2">
			<input
				type="text"
				bind:value={newFolderName}
				disabled={submittingFolder}
				onkeydown={(e) => {
					if (e.key === 'Enter') handleCreateFolder();
					if (e.key === 'Escape') creatingFolder = false;
				}}
				placeholder="Folder name (e.g. Artist or 2024-Album)"
				class="flex-1 rounded-lg border border-neutral-700 bg-neutral-950 px-2.5 py-1.5 text-xs text-white placeholder-neutral-500 focus:border-emerald-500 focus:outline-none"
			/>
			<button
				type="button"
				onclick={handleCreateFolder}
				disabled={!newFolderName.trim() || submittingFolder}
				class="flex items-center gap-1 rounded-lg bg-emerald-600 hover:bg-emerald-500 px-3 py-1.5 text-xs font-bold text-white transition cursor-pointer disabled:opacity-50"
			>
				{#if submittingFolder}
					<Loader2 class="w-3.5 h-3.5 animate-spin" />
				{:else}
					<Check class="w-3.5 h-3.5" />
				{/if}
				<span>Create</span>
			</button>
		</div>
	{/if}

	<!-- Folder Search Bar -->
	<div class="px-3 py-1.5 border-b border-neutral-800 bg-neutral-900/30 flex items-center gap-2">
		<Search class="w-3.5 h-3.5 text-neutral-500 shrink-0" />
		<input
			type="text"
			bind:value={searchQuery}
			oninput={handleSearchInput}
			disabled={disabled}
			placeholder="Search folders anywhere in /music (e.g. artist, album, singles)..."
			class="flex-1 bg-transparent text-xs text-neutral-200 placeholder-neutral-500 focus:outline-none disabled:opacity-50"
		/>
		{#if searching}
			<Loader2 class="w-3.5 h-3.5 animate-spin text-emerald-400 shrink-0" />
		{:else if isSearching}
			<button
				type="button"
				onclick={clearSearch}
				class="p-0.5 rounded text-neutral-400 hover:text-white transition cursor-pointer shrink-0"
				title="Clear search"
			>
				<X class="w-3.5 h-3.5" />
			</button>
		{/if}
	</div>

	<!-- Folder List -->
	<div class="max-h-48 overflow-y-auto divide-y divide-neutral-800/50">
		{#if error}
			<div class="px-3 py-3 text-xs text-rose-400">{error}</div>
		{:else if loading}
			<div class="px-3 py-6 flex items-center justify-center gap-2 text-xs text-neutral-400">
				<Loader2 class="w-4 h-4 animate-spin text-emerald-400" />
				<span>Loading folders...</span>
			</div>
		{:else if displayedFolders.length === 0}
			<div class="px-3 py-5 text-center text-xs text-neutral-500">
				{#if isSearching}
					{searching ? 'Searching folders...' : `No folders matching "${searchQuery.trim()}".`}
				{:else}
					No subfolders here.{audioCount > 0 ? ` (${audioCount} audio files in this folder)` : ''}
				{/if}
			</div>
		{:else}
			{#each displayedFolders as folder}
				<button
					type="button"
					disabled={disabled}
					onclick={() => {
						clearSearch();
						loadFolder(folder.path);
					}}
					class="w-full px-3 py-2 flex items-center justify-between gap-2 text-left text-xs hover:bg-neutral-800/50 transition cursor-pointer disabled:opacity-50"
				>
					<div class="flex items-center gap-2 min-w-0">
						<Folder class="w-4 h-4 text-emerald-400/90 shrink-0" />
						<div class="min-w-0">
							<div class="text-neutral-200 truncate">{folder.name}</div>
							{#if isSearching && folder.path !== folder.name}
								<div class="text-[10px] font-mono text-neutral-500 truncate">/music/{folder.path}</div>
							{/if}
						</div>
					</div>
					<ChevronRight class="w-3.5 h-3.5 text-neutral-600 shrink-0" />
				</button>
			{/each}
		{/if}
	</div>

	<!-- Selected Destination Footer -->
	<div class="px-3 py-2 border-t border-neutral-800 bg-neutral-900/40 flex items-center justify-between gap-2 text-[11px]">
		<div class="flex items-center gap-1.5 min-w-0 font-mono text-neutral-300">
			<span class="text-neutral-500 shrink-0">Destination:</span>
			<span class="text-emerald-300 truncate">/music{currentPath ? `/${currentPath}` : ''}</span>
		</div>
		{#if audioCount > 0}
			<span class="inline-flex items-center gap-1 text-[10px] text-neutral-400 shrink-0">
				<Music class="w-3 h-3 text-emerald-400" />
				{audioCount}
			</span>
		{/if}
	</div>
</div>
