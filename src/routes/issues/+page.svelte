<script lang="ts">
	import type { PageData } from './$types.js';
	import type { Track, AudioFormat, LyricsStatus, CensorshipStatus, QualityRating, FixerRules } from '$lib/types/index.js';
	import {
		formatDuration,
		FORMAT_OPTIONS,
		QUALITY_OPTIONS,
		CENSORSHIP_OPTIONS,
		LYRICS_OPTIONS,
		getFormatBadgeClass,
		getBitrateLabel
	} from '$lib/utils.js';
	import {
		TriangleAlert,
		ShieldAlert,
		FileText,
		Disc3,
		CheckCircle2,
		Search,
		Sparkles,
		Disc,
		ExternalLink,
		ArrowRight,
		Filter,
		RotateCcw,
		Mic2,
		Sliders,
		ChevronDown,
		ChevronUp,
		Info,
		ShieldCheck,
		Music2,
		RefreshCw
	} from '@lucide/svelte';
	import CustomCheckbox from '$lib/components/CustomCheckbox.svelte';
	import { goto, invalidateAll } from '$app/navigation';
	import { alertAction } from '$lib/services/dialog.svelte.js';

	let { data }: { data: PageData } = $props();

	let tracks = $state<Track[]>([...data.tracks]);

	// Interactive Global Fixer Rules Studio state
	let showRulesStudio = $state(false);
	let isSavingRules = $state(false);
	let rules = $state<Required<FixerRules>>({ ...data.fixerRules });

	// Local interactive search & filters
	let localSearch = $state(data.searchQuery || '');
	let localCensorship = $state<string>('all');
	let localLyrics = $state<string>('all');
	let localQuality = $state<string>('all');
	let localFormat = $state<string>('all');
	let localChecked = $state<string>('all');

	$effect(() => {
		tracks = [...data.tracks];
		rules = { ...data.fixerRules };
	});

	// Derived minimum threshold tiers for the simplified Fixer Rules UI
	type MinQualityTier = 'any' | 'needs_upgrade' | 'acceptable' | 'good' | 'perfect';
	type MinFormatTier = 'any' | '192k' | '256k' | '320k' | 'lossless';
	type MinLyricsTier = 'ignore' | 'any_lyrics' | 'synced_or_plain' | 'synced_only';

	let minQualityTier = $derived.by<MinQualityTier>(() => {
		if (rules.flag_good_quality) return 'perfect';
		if (rules.flag_acceptable_quality) return 'good';
		if (rules.flag_needs_upgrade) return 'acceptable';
		if (rules.flag_bad_quality) return 'needs_upgrade';
		return 'any';
	});

	function setMinQualityTier(tier: MinQualityTier) {
		rules.flag_bad_quality = tier !== 'any';
		rules.flag_needs_upgrade = tier === 'acceptable' || tier === 'good' || tier === 'perfect';
		rules.flag_acceptable_quality = tier === 'good' || tier === 'perfect';
		rules.flag_good_quality = tier === 'perfect';
	}

	let minFormatTier = $derived.by<MinFormatTier>(() => {
		if (rules.flag_lossy) return 'lossless';
		if (rules.min_bitrate_kbps >= 320 || (rules.flag_mp3_v0 && rules.flag_aac_256)) return '320k';
		if (rules.min_bitrate_kbps >= 256 || rules.flag_mp3_192) return '256k';
		if (rules.min_bitrate_kbps >= 192 || rules.flag_mp3_128) return '192k';
		return 'any';
	});

	function setMinFormatTier(tier: MinFormatTier) {
		rules.flag_lossy = tier === 'lossless';
		rules.flag_mp3 = tier === 'lossless';
		rules.flag_mp3_320 = tier === 'lossless';
		rules.flag_mp3_v0 = tier === 'lossless' || tier === '320k';
		rules.flag_aac_256 = tier === 'lossless' || tier === '320k';
		rules.flag_ogg = tier === 'lossless' || tier === '320k';
		rules.flag_mp3_192 = tier === 'lossless' || tier === '320k' || tier === '256k';
		rules.flag_mp3_128 = tier !== 'any';
		rules.flag_other_format = tier !== 'any';
		rules.min_bitrate_kbps =
			tier === '192k' ? 192 : tier === '256k' ? 256 : tier === '320k' ? 320 : 0;
	}

	let minLyricsTier = $derived.by<MinLyricsTier>(() => {
		if (!rules.flag_missing_lyrics && !rules.flag_unsynced_lyrics && !rules.flag_plain_lyrics) {
			return 'ignore';
		}
		if (rules.flag_plain_lyrics) return 'synced_only';
		if (rules.flag_unsynced_lyrics) return 'synced_or_plain';
		return 'any_lyrics';
	});

	function setMinLyricsTier(tier: MinLyricsTier) {
		rules.flag_missing_lyrics = tier !== 'ignore';
		rules.flag_unsynced_lyrics = tier === 'synced_or_plain' || tier === 'synced_only';
		rules.flag_plain_lyrics = tier === 'synced_only';
	}

	function applyRulesPreset(preset: 'balanced' | 'audiophile' | 'high_bitrate' | 'relaxed') {
		if (preset === 'balanced') {
			rules = {
				flag_bad_quality: true,
				flag_needs_upgrade: true,
				flag_acceptable_quality: false,
				flag_good_quality: false,
				flag_lossy: false,
				flag_mp3: false,
				flag_mp3_320: false,
				flag_mp3_v0: false,
				flag_mp3_192: false,
				flag_mp3_128: false,
				flag_aac_256: false,
				flag_ogg: false,
				flag_other_format: false,
				flag_wav_aiff: false,
				min_bitrate_kbps: 0,
				flag_censored: true,
				flag_clean: false,
				flag_unknown_censorship: false,
				flag_missing_lyrics: true,
				flag_unsynced_lyrics: true,
				flag_plain_lyrics: false,
				flag_censored_lyrics: true,
				flag_missing_tracks: true,
				ignore_manually_checked: false
			};
		} else if (preset === 'audiophile') {
			rules = {
				flag_bad_quality: true,
				flag_needs_upgrade: true,
				flag_acceptable_quality: true,
				flag_good_quality: false,
				flag_lossy: true,
				flag_mp3: true,
				flag_mp3_320: true,
				flag_mp3_v0: true,
				flag_mp3_192: true,
				flag_mp3_128: true,
				flag_aac_256: true,
				flag_ogg: true,
				flag_other_format: true,
				flag_wav_aiff: false,
				min_bitrate_kbps: 0,
				flag_censored: true,
				flag_clean: false,
				flag_unknown_censorship: false,
				flag_missing_lyrics: true,
				flag_unsynced_lyrics: true,
				flag_plain_lyrics: true,
				flag_censored_lyrics: true,
				flag_missing_tracks: true,
				ignore_manually_checked: false
			};
		} else if (preset === 'high_bitrate') {
			rules = {
				flag_bad_quality: true,
				flag_needs_upgrade: true,
				flag_acceptable_quality: true,
				flag_good_quality: false,
				flag_lossy: false,
				flag_mp3: false,
				flag_mp3_320: false,
				flag_mp3_v0: false,
				flag_mp3_192: true,
				flag_mp3_128: true,
				flag_aac_256: false,
				flag_ogg: false,
				flag_other_format: true,
				flag_wav_aiff: false,
				min_bitrate_kbps: 256,
				flag_censored: true,
				flag_clean: false,
				flag_unknown_censorship: false,
				flag_missing_lyrics: true,
				flag_unsynced_lyrics: true,
				flag_plain_lyrics: false,
				flag_censored_lyrics: true,
				flag_missing_tracks: true,
				ignore_manually_checked: false
			};
		} else if (preset === 'relaxed') {
			rules = {
				flag_bad_quality: true,
				flag_needs_upgrade: true,
				flag_acceptable_quality: false,
				flag_good_quality: false,
				flag_lossy: false,
				flag_mp3: false,
				flag_mp3_320: false,
				flag_mp3_v0: false,
				flag_mp3_192: false,
				flag_mp3_128: false,
				flag_aac_256: false,
				flag_ogg: false,
				flag_other_format: false,
				flag_wav_aiff: false,
				min_bitrate_kbps: 0,
				flag_censored: true,
				flag_clean: false,
				flag_unknown_censorship: false,
				flag_missing_lyrics: false,
				flag_unsynced_lyrics: false,
				flag_plain_lyrics: false,
				flag_censored_lyrics: true,
				flag_missing_tracks: true,
				ignore_manually_checked: true
			};
		}
	}

	async function saveGlobalFixerRules() {
		if (isSavingRules) return;
		isSavingRules = true;
		try {
			const res = await fetch('/api/fixer-rules', {
				method: 'PUT',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ rules })
			});
			const resData = await res.json();
			if (res.ok && resData.success) {
				rules = { ...resData.rules };
				await invalidateAll();
			} else {
				await alertAction(resData.error || 'Failed to save global fixer rules', 'Error');
			}
		} catch (err: any) {
			console.error('Failed to save global fixer rules:', err);
			await alertAction(err.message || 'Error saving global fixer rules', 'Error');
		} finally {
			isSavingRules = false;
		}
	}

	// Client-side computed filtered list
	const filteredTracks = $derived.by(() => {
		return tracks.filter((t) => {
			// Search text filter
			if (localSearch.trim()) {
				const q = localSearch.trim().toLowerCase();
				const titleMatch = t.title.toLowerCase().includes(q);
				const artistMatch = (t.artist || '').toLowerCase().includes(q);
				const albumTitleMatch = (t.album_title || '').toLowerCase().includes(q);
				const albumArtistMatch = (t.album_artist || '').toLowerCase().includes(q);
				if (!titleMatch && !artistMatch && !albumTitleMatch && !albumArtistMatch) {
					return false;
				}
			}

			// Censorship filter
			if (localCensorship !== 'all' && t.censorship !== localCensorship) {
				return false;
			}

			// Lyrics filter
			if (localLyrics !== 'all' && t.lyrics !== localLyrics) {
				return false;
			}

			// Quality filter
			if (localQuality !== 'all') {
				if (localQuality === 'issues') {
					if (t.quality_rating !== 'bad' && t.quality_rating !== 'needs_upgrade') return false;
				} else if (t.quality_rating !== localQuality) {
					return false;
				}
			}

			// Format filter
			if (localFormat !== 'all') {
				if (localFormat === 'lossless') {
					if (!['FLAC', 'ALAC', 'WAV', 'AIFF'].includes(t.format)) return false;
				} else if (localFormat === 'mp3') {
					if (!t.format.startsWith('MP3')) return false;
				} else if (t.format !== localFormat) {
					return false;
				}
			}

			// Manually checked filter
			if (localChecked !== 'all') {
				if ((t.manually_checked || 0).toString() !== localChecked) {
					return false;
				}
			}

			return true;
		});
	});

	function resetFilters() {
		localSearch = '';
		localCensorship = 'all';
		localLyrics = 'all';
		localQuality = 'all';
		localFormat = 'all';
		localChecked = 'all';
	}

	function setIssueType(type: string) {
		const params = new URLSearchParams(window.location.search);
		params.set('type', type);
		goto(`/issues?${params.toString()}`);
	}

	async function quickFix(trackId: number, patch: Partial<Track>) {
		try {
			const res = await fetch(`/api/tracks/${trackId}`, {
				method: 'PATCH',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify(patch)
			});

			if (res.ok) {
				const resData = await res.json();
				const updated: Track = resData.track;
				const idx = tracks.findIndex((t) => t.id === trackId);
				if (idx !== -1) {
					tracks[idx] = updated;
				}
				await invalidateAll();
			}
		} catch (err) {
			console.error('Failed to quick-fix track:', err);
		}
	}
</script>

<div class="mx-auto max-w-7xl px-4 py-6 sm:px-6">
	<!-- Page Header -->
	<div class="mb-5 flex flex-col md:flex-row md:items-center md:justify-between gap-3">
		<div>
			<div class="flex items-center gap-2 text-xs font-bold uppercase tracking-widest text-emerald-400">
				<TriangleAlert class="h-4 w-4 text-emerald-400" />
				Trax Vault Fixer
			</div>
			<h1 class="mt-1 text-2xl sm:text-3xl font-black text-white">
				Track Fixer
			</h1>
			<p class="mt-1 text-xs text-neutral-400">
				Audit and repair audio fidelity, sync companion lyrics, and resolve library quality issues.
			</p>
		</div>

		<button
			type="button"
			onclick={() => (showRulesStudio = !showRulesStudio)}
			class="self-start md:self-auto flex items-center gap-2 rounded-xl border {showRulesStudio
				? 'border-emerald-500/50 bg-emerald-500/15 text-emerald-300'
				: 'border-neutral-800 bg-neutral-900/80 text-neutral-300 hover:text-white hover:bg-neutral-800/90'} px-4 py-2 text-xs font-bold transition shadow-sm cursor-pointer"
		>
			<Sliders class="h-3.5 w-3.5 text-emerald-400" />
			<span>{showRulesStudio ? 'Close Fixer Rules Studio' : 'Configure Global Fixer Rules'}</span>
			{#if showRulesStudio}
				<ChevronUp class="h-3.5 w-3.5 text-emerald-400" />
			{:else}
				<ChevronDown class="h-3.5 w-3.5 text-neutral-400" />
			{/if}
		</button>
	</div>

	<!-- Global Rules & Standards Banner + Interactive Control Studio -->
	<div class="mb-6 rounded-2xl border border-neutral-800 bg-neutral-900/60 p-4 sm:p-5 backdrop-blur-md shadow-xl">
		<div class="flex flex-wrap items-center justify-between gap-3 mb-3.5">
			<div class="flex items-center gap-2.5">
				<div class="flex h-8 w-8 items-center justify-center rounded-lg bg-emerald-500/15 text-emerald-400 border border-emerald-500/30">
					<ShieldCheck class="h-4 w-4" />
				</div>
				<div>
					<h2 class="text-xs sm:text-sm font-bold text-white flex items-center gap-2">
						Vault Global Quality Standards
						<span class="rounded bg-emerald-950/80 border border-emerald-500/40 px-1.5 py-0.5 text-[10px] font-mono text-emerald-300 font-bold">
							Global Rules
						</span>
					</h2>
					<p class="text-[11px] text-neutral-400 mt-0.5">
						You have full control over what counts as <strong class="text-rose-300">Bad (Flagged)</strong> vs <strong class="text-emerald-300">Still Good (Healthy)</strong> across your entire library.
					</p>
				</div>
			</div>

			<button
				type="button"
				onclick={() => (showRulesStudio = !showRulesStudio)}
				class="px-3 py-1.5 rounded-xl text-xs font-semibold border transition cursor-pointer flex items-center gap-1.5 {showRulesStudio
					? 'bg-neutral-800 border-neutral-700 text-neutral-200 hover:bg-neutral-700'
					: 'bg-emerald-500/15 border-emerald-500/40 text-emerald-300 hover:bg-emerald-500/25'}"
			>
				<Sliders class="h-3.5 w-3.5 text-emerald-400" />
				<span>{showRulesStudio ? 'Hide Controls' : 'Customize What Counts as Bad vs. Good'}</span>
			</button>
		</div>

		<!-- 4 Pillars Live Summary Grid -->
		<div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
			<!-- 1. Audio Fidelity -->
			<div class="rounded-xl border border-neutral-800/80 bg-neutral-950/50 p-3 flex flex-col justify-between">
				<div>
					<div class="flex items-center justify-between text-xs font-bold text-white mb-1.5">
						<span class="flex items-center gap-1.5">
							<Disc3 class="h-3.5 w-3.5 text-emerald-400" />
							Audio Fidelity
						</span>
						<span class="text-[9px] font-mono font-bold text-emerald-400 bg-emerald-950/60 px-1.5 py-0.2 rounded border border-emerald-500/30">
							{rules.flag_lossy ? 'Lossless Only' : rules.min_bitrate_kbps > 0 ? `≥ ${rules.min_bitrate_kbps} kbps` : 'Custom'}
						</span>
					</div>
					<p class="text-[11px] text-neutral-400 leading-relaxed">
						{#if rules.flag_lossy}
							Only FLAC, ALAC, WAV, AIFF lossless files count as good.
						{:else if rules.flag_mp3}
							Lossless & AAC/OGG allowed; all MP3 files flagged as bad.
						{:else}
							Lossless & high-bitrate formats accepted as good.
						{/if}
					</p>
				</div>
				<div class="mt-2.5 pt-2 border-t border-neutral-800/60 text-[10px] text-neutral-400 flex items-center gap-1.5">
					<span class="w-1.5 h-1.5 rounded-full bg-rose-400 shrink-0"></span>
					<span class="truncate">
						Flags: {[
							rules.flag_bad_quality && 'Bad',
							rules.flag_needs_upgrade && 'Needs Upgrade',
							rules.flag_acceptable_quality && 'Acceptable',
							rules.flag_good_quality && 'Good',
							rules.flag_lossy && 'All Lossy',
							!rules.flag_lossy && rules.flag_mp3 && 'All MP3',
							rules.min_bitrate_kbps > 0 && `<${rules.min_bitrate_kbps}k`
						].filter(Boolean).join(', ') || 'None'}
					</span>
				</div>
			</div>

			<!-- 2. Synced Lyrics -->
			<div class="rounded-xl border border-neutral-800/80 bg-neutral-950/50 p-3 flex flex-col justify-between">
				<div>
					<div class="flex items-center justify-between text-xs font-bold text-white mb-1.5">
						<span class="flex items-center gap-1.5">
							<FileText class="h-3.5 w-3.5 text-emerald-400" />
							Lyrics & Karaoke
						</span>
						<span class="text-[9px] font-mono font-bold text-emerald-400 bg-emerald-950/60 px-1.5 py-0.2 rounded border border-emerald-500/30">
							{rules.flag_plain_lyrics ? 'Synced LRC Only' : 'LRC & Text'}
						</span>
					</div>
					<p class="text-[11px] text-neutral-400 leading-relaxed">
						Synced LRC & ♪ Instrumental are always good. {!rules.flag_plain_lyrics ? 'Plain .txt lyrics are also accepted.' : 'Plain .txt lyrics are flagged.'}
					</p>
				</div>
				<div class="mt-2.5 pt-2 border-t border-neutral-800/60 text-[10px] text-neutral-400 flex items-center gap-1.5">
					<span class="w-1.5 h-1.5 rounded-full bg-amber-400 shrink-0"></span>
					<span class="truncate">
						Flags: {[
							rules.flag_missing_lyrics && 'Missing',
							rules.flag_unsynced_lyrics && 'Unsynced LRC',
							rules.flag_censored_lyrics && 'Censored LRC',
							rules.flag_plain_lyrics && 'Plain .txt'
						].filter(Boolean).join(', ') || 'None'}
					</span>
				</div>
			</div>

			<!-- 3. Explicit / Censorship -->
			<div class="rounded-xl border border-neutral-800/80 bg-neutral-950/50 p-3 flex flex-col justify-between">
				<div>
					<div class="flex items-center justify-between text-xs font-bold text-white mb-1.5">
						<span class="flex items-center gap-1.5">
							<ShieldAlert class="h-3.5 w-3.5 text-emerald-400" />
							Authenticity
						</span>
						<span class="text-[9px] font-mono font-bold text-emerald-400 bg-emerald-950/60 px-1.5 py-0.2 rounded border border-emerald-500/30">
							{rules.flag_clean ? 'Strict Explicit' : 'Uncensored'}
						</span>
					</div>
					<p class="text-[11px] text-neutral-400 leading-relaxed">
						Explicit & Instrumental tracks are good. {!rules.flag_clean ? 'Clean original tracks are also good.' : 'Clean tracks are flagged.'}
					</p>
				</div>
				<div class="mt-2.5 pt-2 border-t border-neutral-800/60 text-[10px] text-neutral-400 flex items-center gap-1.5">
					<span class="w-1.5 h-1.5 rounded-full bg-rose-400 shrink-0"></span>
					<span class="truncate">
						Flags: {[
							rules.flag_censored && 'Censored Radio Edits',
							rules.flag_clean && 'Clean Original',
							rules.flag_unknown_censorship && 'Unverified'
						].filter(Boolean).join(', ') || 'None'}
					</span>
				</div>
			</div>

			<!-- 4. Completeness & Verification -->
			<div class="rounded-xl border border-neutral-800/80 bg-neutral-950/50 p-3 flex flex-col justify-between">
				<div>
					<div class="flex items-center justify-between text-xs font-bold text-white mb-1.5">
						<span class="flex items-center gap-1.5">
							<CheckCircle2 class="h-3.5 w-3.5 text-emerald-400" />
							Verification
						</span>
						<span class="text-[9px] font-mono font-bold text-emerald-400 bg-emerald-950/60 px-1.5 py-0.2 rounded border border-emerald-500/30">
							{rules.ignore_manually_checked ? 'Manual ✓ Overrides' : 'Strict Rules'}
						</span>
					</div>
					<p class="text-[11px] text-neutral-400 leading-relaxed">
						{rules.ignore_manually_checked
							? 'Manually checked (✓) tracks automatically count as Good.'
							: 'All tracks must pass active rules even if manually checked.'}
					</p>
				</div>
				<div class="mt-2.5 pt-2 border-t border-neutral-800/60 text-[10px] text-neutral-400 flex items-center gap-1.5">
					<span class="w-1.5 h-1.5 rounded-full bg-emerald-400 shrink-0"></span>
					<span class="truncate">
						Missing album tracks: {rules.flag_missing_tracks ? 'Flagged as Bad' : 'Ignored'}
					</span>
				</div>
			</div>
		</div>

		<!-- Interactive Global Fixer Rules Control Studio -->
		{#if showRulesStudio}
			<div class="mt-5 pt-5 border-t border-neutral-800 text-xs text-neutral-200 space-y-5 animate-in fade-in duration-150">
				<!-- Presets Bar -->
				<div class="flex flex-wrap items-center justify-between gap-3 bg-neutral-950/70 p-3.5 rounded-xl border border-neutral-800">
					<div class="space-y-0.5">
						<div class="text-xs font-bold text-white flex items-center gap-1.5">
							<Sparkles class="w-3.5 h-3.5 text-emerald-400" />
							<span>Quick Rule Presets</span>
						</div>
						<p class="text-[11px] text-neutral-400">
							Load a starting profile or click any item below to toggle whether it counts as <span class="text-emerald-300 font-semibold">✓ Still Good</span> or <span class="text-rose-300 font-semibold">⚠ Flagged as Bad</span>.
						</p>
					</div>
					<div class="flex flex-wrap items-center gap-2">
						<button
							type="button"
							onclick={() => applyRulesPreset('balanced')}
							class="px-3 py-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 text-[11px] font-semibold text-neutral-200 transition cursor-pointer"
						>
							Balanced Default
						</button>
						<button
							type="button"
							onclick={() => applyRulesPreset('high_bitrate')}
							class="px-3 py-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 text-[11px] font-semibold text-cyan-300 transition cursor-pointer"
						>
							High-Bitrate (≥ 256k)
						</button>
						<button
							type="button"
							onclick={() => applyRulesPreset('audiophile')}
							class="px-3 py-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 text-[11px] font-semibold text-emerald-300 transition cursor-pointer"
						>
							Strict Lossless Only
						</button>
						<button
							type="button"
							onclick={() => applyRulesPreset('relaxed')}
							class="px-3 py-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 text-[11px] font-semibold text-amber-300 transition cursor-pointer"
						>
							Relaxed (Ignore Lyrics)
						</button>
					</div>
				</div>

				<div class="grid grid-cols-1 lg:grid-cols-2 gap-4">
					<!-- Card 1: Minimum Acceptable Audio Quality -->
					<div class="rounded-xl border border-neutral-800 bg-neutral-950/60 p-4 space-y-4">
						<div>
							<h3 class="text-xs font-bold uppercase tracking-wider text-emerald-400 flex items-center gap-1.5">
								<Disc3 class="w-3.5 h-3.5" />
								1. Minimum Acceptable Audio Quality
							</h3>
							<p class="text-[11px] text-neutral-400 mt-0.5">
								Choose the lowest quality rating you accept. Anything below it is automatically flagged.
							</p>
						</div>

						<div class="grid grid-cols-2 sm:grid-cols-5 gap-1.5">
							{#each [
								{ key: 'any', label: 'Any', sub: 'No limit' },
								{ key: 'needs_upgrade', label: 'Needs Upg.', sub: 'Flags Bad' },
								{ key: 'acceptable', label: 'Acceptable', sub: 'Default' },
								{ key: 'good', label: 'Good', sub: 'CD / 320k+' },
								{ key: 'perfect', label: 'Perfect', sub: 'Hi-Res Only' }
							] as opt}
								{@const active = minQualityTier === opt.key}
								<button
									type="button"
									onclick={() => setMinQualityTier(opt.key as MinQualityTier)}
									class="p-2 rounded-xl border text-center transition cursor-pointer {active
										? 'bg-emerald-500/20 border-emerald-400 text-emerald-200 shadow-sm'
										: 'bg-neutral-900/70 border-neutral-800 text-neutral-400 hover:border-neutral-700 hover:text-neutral-200'}"
								>
									<div class="text-[11px] font-bold">{opt.label}</div>
									<div class="text-[9px] opacity-75">{opt.sub}</div>
								</button>
							{/each}
						</div>

						<!-- Live Quality Ladder Preview -->
						<div class="flex flex-wrap items-center gap-1.5 pt-1 text-[10px] font-semibold">
							{#each [
								{ label: 'Perfect', flagged: false },
								{ label: 'Good', flagged: rules.flag_good_quality },
								{ label: 'Acceptable', flagged: rules.flag_acceptable_quality },
								{ label: 'Needs Upgrade', flagged: rules.flag_needs_upgrade },
								{ label: 'Bad', flagged: rules.flag_bad_quality }
							] as tier}
								<span class="px-2 py-0.5 rounded-md border {tier.flagged ? 'bg-rose-950/60 border-rose-500/40 text-rose-300' : 'bg-emerald-950/50 border-emerald-500/30 text-emerald-300'}">
									{tier.flagged ? '⚠' : '✓'} {tier.label}
								</span>
							{/each}
						</div>
					</div>

					<!-- Card 2: Minimum Acceptable Format & Bitrate -->
					<div class="rounded-xl border border-neutral-800 bg-neutral-950/60 p-4 space-y-4">
						<div>
							<h3 class="text-xs font-bold uppercase tracking-wider text-emerald-400 flex items-center gap-1.5">
								<Music2 class="w-3.5 h-3.5" />
								2. Minimum Acceptable Format &amp; Bitrate
							</h3>
							<p class="text-[11px] text-neutral-400 mt-0.5">
								Pick your minimum audio codec/bitrate standard. Lower formats are automatically flagged.
							</p>
						</div>

						<div class="grid grid-cols-2 sm:grid-cols-5 gap-1.5">
							{#each [
								{ key: 'any', label: 'Any Format', sub: 'All codecs' },
								{ key: '192k', label: '≥ 192k', sub: 'No 128k' },
								{ key: '256k', label: '≥ 256k', sub: 'V0 / AAC+' },
								{ key: '320k', label: '≥ 320k', sub: 'MP3 320+' },
								{ key: 'lossless', label: 'Lossless', sub: 'FLAC Only' }
							] as opt}
								{@const active = minFormatTier === opt.key}
								<button
									type="button"
									onclick={() => setMinFormatTier(opt.key as MinFormatTier)}
									class="p-2 rounded-xl border text-center transition cursor-pointer {active
										? 'bg-emerald-500/20 border-emerald-400 text-emerald-200 shadow-sm'
										: 'bg-neutral-900/70 border-neutral-800 text-neutral-400 hover:border-neutral-700 hover:text-neutral-200'}"
								>
									<div class="text-[11px] font-bold">{opt.label}</div>
									<div class="text-[9px] opacity-75">{opt.sub}</div>
								</button>
							{/each}
						</div>

						<div class="flex flex-wrap items-center justify-between gap-3 pt-2 border-t border-neutral-800/80">
							<div class="flex items-center gap-2">
								<label for="fixer-min-bitrate-input" class="text-[11px] font-semibold text-neutral-300">
									Custom Min Bitrate (kbps):
								</label>
								<input
									id="fixer-min-bitrate-input"
									type="number"
									min="0"
									max="5000"
									step="16"
									bind:value={rules.min_bitrate_kbps}
									class="w-20 rounded-lg border border-neutral-700 bg-neutral-900 px-2 py-1 text-xs font-mono text-white focus:border-emerald-500 focus:outline-none"
								/>
							</div>

							<label class="inline-flex items-center gap-2 cursor-pointer select-none">
								<span class="text-[11px] font-semibold text-neutral-300">Flag WAV / AIFF</span>
								<input type="checkbox" bind:checked={rules.flag_wav_aiff} class="sr-only peer" />
								<div class="w-9 h-5 bg-neutral-800 rounded-full peer peer-checked:bg-rose-600 relative after:content-[''] after:absolute after:top-0.5 after:left-0.5 after:w-4 after:h-4 after:bg-white after:rounded-full after:transition-all peer-checked:after:translate-x-4"></div>
							</label>
						</div>
					</div>

					<!-- Card 3: Minimum Acceptable Lyrics Standard -->
					<div class="rounded-xl border border-neutral-800 bg-neutral-950/60 p-4 space-y-4">
						<div>
							<h3 class="text-xs font-bold uppercase tracking-wider text-emerald-400 flex items-center gap-1.5">
								<FileText class="w-3.5 h-3.5" />
								3. Minimum Acceptable Lyrics
							</h3>
							<p class="text-[11px] text-neutral-400 mt-0.5">
								Choose how strict the Fixer should be about companion lyrics (Instrumentals always pass).
							</p>
						</div>

						<div class="grid grid-cols-2 sm:grid-cols-4 gap-1.5">
							{#each [
								{ key: 'ignore', label: 'Ignore', sub: 'No lyrics checks' },
								{ key: 'any_lyrics', label: 'Any Lyrics', sub: 'Flag missing' },
								{ key: 'synced_or_plain', label: 'LRC or .txt', sub: 'Flag unsynced' },
								{ key: 'synced_only', label: 'Synced .lrc', sub: 'Karaoke only' }
							] as opt}
								{@const active = minLyricsTier === opt.key}
								<button
									type="button"
									onclick={() => setMinLyricsTier(opt.key as MinLyricsTier)}
									class="p-2 rounded-xl border text-center transition cursor-pointer {active
										? 'bg-emerald-500/20 border-emerald-400 text-emerald-200 shadow-sm'
										: 'bg-neutral-900/70 border-neutral-800 text-neutral-400 hover:border-neutral-700 hover:text-neutral-200'}"
								>
									<div class="text-[11px] font-bold">{opt.label}</div>
									<div class="text-[9px] opacity-75">{opt.sub}</div>
								</button>
							{/each}
						</div>

						<div class="pt-2 border-t border-neutral-800/80 flex items-center justify-between">
							<div>
								<div class="text-xs font-semibold text-white">Flag Censored Lyrics</div>
								<div class="text-[10px] text-neutral-400">Flag .lrc files containing bleeps or asterisks (e.g. f***)</div>
							</div>
							<label class="inline-flex items-center cursor-pointer shrink-0">
								<input type="checkbox" bind:checked={rules.flag_censored_lyrics} class="sr-only peer" />
								<div class="w-10 h-5 bg-neutral-800 rounded-full peer peer-checked:bg-rose-600 relative after:content-[''] after:absolute after:top-0.5 after:left-0.5 after:w-4 after:h-4 after:bg-white after:rounded-full after:transition-all peer-checked:after:translate-x-5"></div>
							</label>
						</div>
					</div>

					<!-- Card 4: Other Checks (Clean Toggles) -->
					<div class="rounded-xl border border-neutral-800 bg-neutral-950/60 p-4 space-y-3">
						<div>
							<h3 class="text-xs font-bold uppercase tracking-wider text-emerald-400 flex items-center gap-1.5">
								<ShieldAlert class="w-3.5 h-3.5" />
								4. Other Checks &amp; Toggles
							</h3>
							<p class="text-[11px] text-neutral-400 mt-0.5">
								Toggle censorship checks, missing album songs, and manual verification override.
							</p>
						</div>

						<div class="space-y-2.5">
							<div class="flex items-center justify-between p-2.5 rounded-lg bg-neutral-900/60 border border-neutral-800/80">
								<div>
									<div class="text-xs font-semibold text-white">Flag Censored / Radio Edits</div>
									<div class="text-[10px] text-neutral-400">Flag bleeped or muted tracks needing explicit versions</div>
								</div>
								<label class="inline-flex items-center cursor-pointer shrink-0">
									<input type="checkbox" bind:checked={rules.flag_censored} class="sr-only peer" />
									<div class="w-10 h-5 bg-neutral-800 rounded-full peer peer-checked:bg-rose-600 relative after:content-[''] after:absolute after:top-0.5 after:left-0.5 after:w-4 after:h-4 after:bg-white after:rounded-full after:transition-all peer-checked:after:translate-x-5"></div>
								</label>
							</div>

							<div class="flex items-center justify-between p-2.5 rounded-lg bg-neutral-900/60 border border-neutral-800/80">
								<div>
									<div class="text-xs font-semibold text-white">Flag Missing Album Songs</div>
									<div class="text-[10px] text-neutral-400">Flag tracks missing from tagged releases on disk</div>
								</div>
								<label class="inline-flex items-center cursor-pointer shrink-0">
									<input type="checkbox" bind:checked={rules.flag_missing_tracks} class="sr-only peer" />
									<div class="w-10 h-5 bg-neutral-800 rounded-full peer peer-checked:bg-rose-600 relative after:content-[''] after:absolute after:top-0.5 after:left-0.5 after:w-4 after:h-4 after:bg-white after:rounded-full after:transition-all peer-checked:after:translate-x-5"></div>
								</label>
							</div>

							<div class="flex items-center justify-between p-2.5 rounded-lg bg-neutral-900/60 border border-neutral-800/80">
								<div>
									<div class="text-xs font-semibold text-white">Flag Unknown Censorship</div>
									<div class="text-[10px] text-neutral-400">Flag tracks not yet tagged as explicit or clean</div>
								</div>
								<label class="inline-flex items-center cursor-pointer shrink-0">
									<input type="checkbox" bind:checked={rules.flag_unknown_censorship} class="sr-only peer" />
									<div class="w-10 h-5 bg-neutral-800 rounded-full peer peer-checked:bg-rose-600 relative after:content-[''] after:absolute after:top-0.5 after:left-0.5 after:w-4 after:h-4 after:bg-white after:rounded-full after:transition-all peer-checked:after:translate-x-5"></div>
								</label>
							</div>

							<div class="flex items-center justify-between p-2.5 rounded-lg bg-neutral-900/60 border border-neutral-800/80">
								<div>
									<div class="text-xs font-semibold text-white">Flag Clean Originals</div>
									<div class="text-[10px] text-neutral-400">Flag songs originally recorded without profanity</div>
								</div>
								<label class="inline-flex items-center cursor-pointer shrink-0">
									<input type="checkbox" bind:checked={rules.flag_clean} class="sr-only peer" />
									<div class="w-10 h-5 bg-neutral-800 rounded-full peer peer-checked:bg-rose-600 relative after:content-[''] after:absolute after:top-0.5 after:left-0.5 after:w-4 after:h-4 after:bg-white after:rounded-full after:transition-all peer-checked:after:translate-x-5"></div>
								</label>
							</div>

							<div class="flex items-center justify-between p-2.5 rounded-lg bg-neutral-900/60 border border-neutral-800/80">
								<div>
									<div class="text-xs font-semibold text-emerald-300">Trust Manually Checked (✓) Tracks</div>
									<div class="text-[10px] text-neutral-400">Hide songs you manually marked verified from Fixer</div>
								</div>
								<label class="inline-flex items-center cursor-pointer shrink-0">
									<input type="checkbox" bind:checked={rules.ignore_manually_checked} class="sr-only peer" />
									<div class="w-10 h-5 bg-neutral-800 rounded-full peer peer-checked:bg-emerald-500 relative after:content-[''] after:absolute after:top-0.5 after:left-0.5 after:w-4 after:h-4 after:bg-white after:rounded-full after:transition-all peer-checked:after:translate-x-5"></div>
								</label>
							</div>
						</div>
					</div>
				</div>

				<!-- Save & Apply Global Rules Action Bar -->
				<div class="flex flex-wrap items-center justify-between gap-3 pt-3 border-t border-neutral-800">
					<p class="text-[11px] text-neutral-400">
						Saving will apply these rules globally and immediately recompute <code class="text-emerald-400">Needs Attention</code> across all <strong class="text-white">{data.stats.total_tracks}</strong> songs in your Vault.
					</p>
					<div class="flex items-center gap-2.5 ml-auto">
						<button
							type="button"
							onclick={() => {
								rules = { ...data.fixerRules };
								showRulesStudio = false;
							}}
							class="px-4 py-2 rounded-xl bg-neutral-800 hover:bg-neutral-700 border border-neutral-700 text-xs font-semibold text-neutral-300 transition cursor-pointer"
						>
							Cancel
						</button>
						<button
							type="button"
							onclick={saveGlobalFixerRules}
							disabled={isSavingRules}
							class="px-5 py-2 rounded-xl bg-gradient-to-r from-emerald-500 to-teal-400 hover:from-emerald-400 hover:to-teal-300 text-neutral-950 font-bold text-xs shadow-lg shadow-emerald-500/20 transition cursor-pointer disabled:opacity-50 flex items-center gap-1.5"
						>
							{#if isSavingRules}
								<RefreshCw class="w-3.5 h-3.5 animate-spin" />
								<span>Recomputing Vault...</span>
							{:else}
								<CheckCircle2 class="w-4 h-4" />
								<span>Save & Recompute Entire Vault</span>
							{/if}
						</button>
					</div>
				</div>
			</div>
		{/if}
	</div>

	<!-- Top Issue Type Tabs -->
	<div class="mb-5 flex flex-wrap items-center gap-2 border-b border-neutral-800 pb-3">
		<button
			type="button"
			onclick={() => setIssueType('all_issues')}
			class="flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition {data.activeType === 'all_issues' ? 'bg-emerald-600 text-white shadow-sm shadow-emerald-600/30' : 'bg-neutral-900 text-neutral-400 hover:bg-neutral-800 hover:text-neutral-200'}"
		>
			<TriangleAlert class="h-3.5 w-3.5" />
			All Issues ({data.stats.total_needs_attention})
		</button>

		<button
			type="button"
			onclick={() => setIssueType('bad_quality')}
			class="flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition {data.activeType === 'bad_quality' ? 'bg-rose-600 text-white shadow-sm shadow-rose-600/30' : 'bg-neutral-900 text-neutral-400 hover:bg-neutral-800 hover:text-neutral-200'}"
		>
			<Disc3 class="h-3.5 w-3.5" />
			Bad Quality ({data.stats.bad_quality_count})
		</button>

		<button
			type="button"
			onclick={() => setIssueType('censored')}
			class="flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition {data.activeType === 'censored' ? 'bg-rose-600 text-white shadow-sm shadow-rose-600/30' : 'bg-neutral-900 text-neutral-400 hover:bg-neutral-800 hover:text-neutral-200'}"
		>
			<ShieldAlert class="h-3.5 w-3.5" />
			Censored ({data.stats.censored_count})
		</button>

		<button
			type="button"
			onclick={() => setIssueType('missing_lyrics')}
			class="flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition {data.activeType === 'missing_lyrics' ? 'bg-amber-600 text-white shadow-sm shadow-amber-600/30' : 'bg-neutral-900 text-neutral-400 hover:bg-neutral-800 hover:text-neutral-200'}"
		>
			<FileText class="h-3.5 w-3.5" />
			Missing Lyrics ({data.stats.missing_lyrics_count})
		</button>

		<button
			type="button"
			onclick={() => setIssueType('unsynced_lyrics')}
			class="flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition {data.activeType === 'unsynced_lyrics' ? 'bg-amber-700 text-white shadow-sm shadow-amber-700/30' : 'bg-neutral-900 text-neutral-400 hover:bg-neutral-800 hover:text-neutral-200'}"
		>
			<FileText class="h-3.5 w-3.5 text-amber-300" />
			Unsynced LRC ({data.stats.unsynced_lyrics_count})
		</button>

		<button
			type="button"
			onclick={() => setIssueType('censored_lyrics')}
			class="flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition {data.activeType === 'censored_lyrics' ? 'bg-orange-600 text-white shadow-sm shadow-orange-600/30' : 'bg-neutral-900 text-neutral-400 hover:bg-neutral-800 hover:text-neutral-200'}"
		>
			<FileText class="h-3.5 w-3.5 text-orange-300" />
			Censored LRC ({data.stats.censored_lyrics_count || 0})
		</button>

		{#if (data.stats.missing_tracks_count || 0) > 0}
			<button
				type="button"
				onclick={() => setIssueType('missing_tracks')}
				class="flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition {data.activeType === 'missing_tracks' ? 'bg-rose-700 text-white shadow-sm shadow-rose-700/30' : 'bg-neutral-900 text-neutral-400 hover:bg-neutral-800 hover:text-neutral-200'}"
				title="Show missing songs from tagged releases"
			>
				<TriangleAlert class="h-3.5 w-3.5 text-rose-400" />
				Missing Songs ({data.stats.missing_tracks_count})
			</button>
		{/if}

		<button
			type="button"
			onclick={() => setIssueType('unverified')}
			class="flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition {data.activeType === 'unverified' ? 'bg-amber-700 text-white shadow-sm shadow-amber-700/30' : 'bg-neutral-900 text-neutral-400 hover:bg-neutral-800 hover:text-neutral-200'}"
			title="Show songs not yet manually checked"
		>
			<TriangleAlert class="h-3.5 w-3.5 text-amber-400" />
			Unverified ({data.stats.total_tracks - (data.stats.checked_tracks_count || 0)})
		</button>
	</div>

	<!-- Local Multi-Criteria Filter & Search Toolbar -->
	<div class="mb-6 rounded-2xl border border-neutral-800 bg-neutral-900/60 p-4 shadow-lg backdrop-blur">
		<div class="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
			<!-- Instant Text Search Input -->
			<div class="relative flex-1">
				<Search class="absolute left-3.5 top-1/2 -translate-y-1/2 h-4 w-4 text-neutral-500" />
				<input
					type="text"
					bind:value={localSearch}
					placeholder="Instant filter by song title, artist, or album..."
					class="w-full rounded-xl border border-neutral-700 bg-neutral-950 pl-10 pr-4 py-2 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
				/>
			</div>

			<!-- Filter Selects -->
			<div class="flex flex-wrap items-center gap-2">
				<!-- Verification Filter -->
				<select
					bind:value={localChecked}
					class="rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-neutral-200 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
				>
					<option value="all">All Verification</option>
					<option value="0">Unverified Only</option>
					<option value="1">Checked Only</option>
				</select>
				<!-- Censorship Filter -->
				<select
					bind:value={localCensorship}
					class="rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-neutral-200 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
				>
					<option value="all">All Censorship</option>
					<option value="censored">Censored Only</option>
					<option value="explicit">Explicit Only</option>
					<option value="clean_original">Clean Original</option>
				</select>

				<!-- Lyrics Filter -->
				<select
					bind:value={localLyrics}
					class="rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-neutral-200 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
				>
					<option value="all">All Lyrics</option>
					<option value="missing">Missing Lyrics</option>
					<option value="censored_lrc">Censored .LRC</option>
					<option value="unsynced_lrc">Unsynced .LRC</option>
					<option value="plain_txt">Plain TXT</option>
					<option value="synced_lrc">Synced .LRC</option>
					<option value="instrumental">Instrumental</option>
				</select>

				<!-- Quality Filter -->
				<select
					bind:value={localQuality}
					class="rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-neutral-200 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
				>
					<option value="all">All Qualities</option>
					<option value="issues">Bad / Needs Upgrade</option>
					<option value="good">Good</option>
					<option value="perfect">Perfect</option>
					<option value="acceptable">Acceptable</option>
				</select>

				<!-- Format Filter -->
				<select
					bind:value={localFormat}
					class="rounded-xl border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs text-neutral-200 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
				>
					<option value="all">All Formats</option>
					<option value="lossless">FLAC / Lossless</option>
					<option value="mp3">MP3 Any Bitrate</option>
					<option value="MP3_320">MP3 320kbps</option>
					<option value="MP3_128">MP3 128kbps (Bad)</option>
				</select>

				{#if localSearch || localCensorship !== 'all' || localLyrics !== 'all' || localQuality !== 'all' || localFormat !== 'all'}
					<button
						type="button"
						onclick={resetFilters}
						class="flex items-center gap-1 rounded-xl bg-neutral-800 px-3 py-2 text-xs font-semibold text-neutral-300 hover:bg-neutral-700 hover:text-white transition"
						title="Reset all filters"
					>
						<RotateCcw class="h-3 w-3" />
						Reset
					</button>
				{/if}
			</div>
		</div>

		<div class="mt-2.5 flex items-center justify-between text-xs text-neutral-400">
			<span>
				Showing <strong class="text-emerald-400 font-bold">{filteredTracks.length}</strong> of {tracks.length} loaded songs
			</span>
			{#if filteredTracks.length < tracks.length}
				<span class="text-[11px] text-amber-400">
					Filters active
				</span>
			{/if}
		</div>
	</div>

	<!-- Track Issues Table -->
	{#if filteredTracks.length > 0}
		<div class="overflow-hidden rounded-2xl border border-neutral-800 bg-neutral-900/30">
			<div class="divide-y divide-neutral-800/60">
				{#each filteredTracks as track (track.id)}
					<div class="group flex flex-col gap-2.5 p-3.5 transition hover:bg-neutral-900/50 {track.needs_attention ? 'border-l-4 border-l-amber-500/80 bg-amber-500/[0.02]' : track.manually_checked === 1 ? 'border-l-4 border-l-emerald-500/60 bg-emerald-500/[0.02]' : ''}">
						<!-- Line 1: Track & Album Info + Bitrate + Album Link -->
						<div class="flex items-center justify-between gap-3 min-w-0">
							<div class="flex items-center gap-3 min-w-0 flex-1">
								<!-- Manual Checkbox -->
								<div
									class="flex items-center shrink-0"
									title={track.manually_checked === 1 ? 'Marked as manually checked & verified (Click to uncheck)' : 'Click to mark as manually checked'}
								>
									<CustomCheckbox
										checked={track.manually_checked === 1}
										onchange={(checked) => quickFix(track.id, { manually_checked: checked ? 1 : 0 })}
									/>
								</div>

								<!-- Album Cover Thumbnail -->
								<a href="/album/{track.album_id}" class="relative h-10 w-10 shrink-0 overflow-hidden rounded-lg bg-neutral-950 border border-neutral-800">
									{#if track.album_cover_url}
										<img
											src={track.album_cover_url}
											alt={track.album_title || ''}
											class="h-full w-full object-cover"
											onerror={(e) => {
												(e.currentTarget as HTMLElement).style.display = 'none';
											}}
										/>
									{:else}
										<div class="flex h-full w-full items-center justify-center text-neutral-600">
											<Disc class="h-5 w-5 opacity-40" />
										</div>
									{/if}
								</a>

								<!-- Title & Meta -->
								<div class="min-w-0 flex-1">
									<div class="flex items-center gap-2">
										<span class="w-5 text-right font-mono text-neutral-500 text-xs shrink-0">
											{track.track_number}
										</span>
										<span class="truncate font-bold text-sm {track.manually_checked === 1 ? 'text-emerald-100' : 'text-neutral-100'}" title={track.title}>
											{track.title}
										</span>
										{#if track.manually_checked === 1}
											<span
												class="inline-flex items-center gap-1 rounded bg-emerald-500/10 px-1.5 py-0.5 text-[10px] font-semibold text-emerald-400 border border-emerald-500/30"
											>
												<CheckCircle2 class="h-3 w-3" />
												Verified
											</span>
										{/if}
									</div>

									<div class="flex flex-wrap items-center gap-1.5 text-xs text-neutral-400 mt-0.5">
										<span class="truncate text-neutral-300">
											{track.artist || track.album_artist || 'Unknown Artist'}
										</span>
										<span>•</span>
										<a
											href="/album/{track.album_id}"
											class="truncate hover:text-emerald-300 transition"
											title="Open album"
										>
											{track.album_title}
										</a>
										{#if track.duration_ms}
											<span>•</span>
											<span class="font-mono text-neutral-500">{formatDuration(track.duration_ms)}</span>
										{/if}
										<span>•</span>
										<span class="rounded bg-neutral-800/80 px-1.5 py-0.2 text-[10px] font-mono text-neutral-300 border border-neutral-700/60">
											{getBitrateLabel(track.format, track.bitrate_kbps)}
										</span>
									</div>
								</div>
							</div>

							<!-- Album Link -->
							<a
								href="/album/{track.album_id}"
								class="shrink-0 rounded-lg bg-neutral-800 p-2 text-neutral-400 hover:text-white hover:bg-neutral-700 transition"
								title="View in Album"
							>
								<ArrowRight class="h-4 w-4" />
							</a>
						</div>

						<!-- Line 2: Direct Choice Selectors + Quick Verify -->
						<div class="flex flex-wrap items-center gap-2 pl-8 sm:pl-13">
							<!-- Format Dropdown -->
							<select
								value={track.format}
								onchange={(e) => quickFix(track.id, { format: e.currentTarget.value as AudioFormat })}
								class="rounded-lg border px-2 py-1 text-xs font-semibold uppercase {getFormatBadgeClass(track.format)} focus:outline-none focus:ring-1 focus:ring-emerald-500 cursor-pointer"
								title="Change Format"
							>
								{#each FORMAT_OPTIONS as opt}
									<option value={opt.value} class="bg-neutral-900 text-neutral-200">{opt.label}</option>
								{/each}
							</select>

							<!-- Quality Dropdown -->
							<select
								value={track.quality_rating}
								onchange={(e) => quickFix(track.id, { quality_rating: e.currentTarget.value as QualityRating })}
								class="rounded-lg border px-2 py-1 text-xs font-medium {QUALITY_OPTIONS.find(q => q.value === track.quality_rating)?.color} focus:outline-none focus:ring-1 focus:ring-emerald-500 cursor-pointer"
								title="Change Quality"
							>
								{#each QUALITY_OPTIONS as q}
									<option value={q.value} class="bg-neutral-900 text-neutral-200">{q.label}</option>
								{/each}
							</select>

							<!-- Censorship Dropdown -->
							<select
								value={track.censorship}
								onchange={(e) => quickFix(track.id, { censorship: e.currentTarget.value as CensorshipStatus })}
								class="rounded-lg border px-2 py-1 text-xs font-medium {CENSORSHIP_OPTIONS.find(c => c.value === track.censorship)?.color} focus:outline-none focus:ring-1 focus:ring-emerald-500 cursor-pointer"
								title="Change Censorship"
							>
								{#each CENSORSHIP_OPTIONS as c}
									<option value={c.value} class="bg-neutral-900 text-neutral-200">{c.label}</option>
								{/each}
							</select>

							<!-- Lyrics Dropdown -->
							<select
								value={track.lyrics}
								onchange={(e) => quickFix(track.id, { lyrics: e.currentTarget.value as LyricsStatus })}
								class="rounded-lg border px-2 py-1 text-xs font-medium {LYRICS_OPTIONS.find(l => l.value === track.lyrics)?.color} focus:outline-none focus:ring-1 focus:ring-emerald-500 cursor-pointer"
								title="Change Lyrics"
							>
								{#each LYRICS_OPTIONS as l}
									<option value={l.value} class="bg-neutral-900 text-neutral-200">{l.label}</option>
								{/each}
							</select>

							<!-- Make LRC Button -->
							<a
								href="/lrc-maker?trackId={track.id}"
								class="rounded-lg border border-neutral-700 bg-neutral-900 px-2 py-1 text-xs font-medium text-neutral-300 hover:text-emerald-400 hover:border-emerald-500/40 hover:bg-emerald-950/20 transition flex items-center gap-1"
								title="Open in LRC Maker"
							>
								<Mic2 class="h-3 w-3" />
								<span>LRC</span>
							</a>

							<!-- Verify button -->
							{#if track.manually_checked !== 1}
								<button
									type="button"
									onclick={() => quickFix(track.id, { manually_checked: 1 })}
									class="rounded-lg bg-emerald-950/80 hover:bg-emerald-900 border border-emerald-700/80 px-2.5 py-1 text-xs font-semibold text-emerald-300 transition active:scale-95"
									title="Mark as manually checked & verified"
								>
									✓ Verify
								</button>
							{/if}

							{#if track.notes}
								<span class="text-[11px] italic text-neutral-500 truncate max-w-xs">
									"{track.notes}"
								</span>
							{/if}
						</div>
					</div>
				{/each}
			</div>
		</div>
	{:else}
		<div class="flex flex-col items-center justify-center rounded-3xl border border-dashed border-neutral-800 py-16 text-center">
			<CheckCircle2 class="h-12 w-12 text-emerald-400 mb-3" />
			<h3 class="text-lg font-bold text-white">No Tracks Match These Criteria!</h3>
			<p class="mt-1 text-xs text-neutral-400 max-w-sm">
				Try adjusting your filters or search terms.
			</p>
			{#if localSearch || localCensorship !== 'all' || localLyrics !== 'all' || localQuality !== 'all' || localFormat !== 'all'}
				<button
					type="button"
					onclick={resetFilters}
					class="mt-4 rounded-xl bg-neutral-800 px-4 py-2 text-xs font-semibold text-neutral-200 hover:bg-neutral-700"
				>
					Clear Local Filters
				</button>
			{:else}
				<a
					href="/"
					class="mt-4 rounded-xl bg-neutral-800 px-4 py-2 text-xs font-semibold text-neutral-200 hover:bg-neutral-700"
				>
					Return to Vault
				</a>
			{/if}
		</div>
	{/if}
</div>
