<script lang="ts">
	import { X, ZoomIn, ZoomOut, RotateCcw, Check, Move } from '@lucide/svelte';

	let {
		file,
		onCancel,
		onConfirm
	}: {
		file: File | null;
		onCancel: () => void;
		onConfirm: (croppedFile: File) => void;
	} = $props();

	const VIEWPORT_SIZE = 320;
	const EXPORT_SIZE = 1200;

	let imageUrl = $state<string | null>(null);
	let imgEl = $state<HTMLImageElement | null>(null);
	let naturalWidth = $state(0);
	let naturalHeight = $state(0);

	let zoom = $state(1);
	let offsetX = $state(0);
	let offsetY = $state(0);

	let isDragging = $state(false);
	let dragStartX = 0;
	let dragStartY = 0;
	let startOffsetX = 0;
	let startOffsetY = 0;
	let isExporting = $state(false);

	// Base scale so the shorter side fills the square viewport at zoom = 1
	const baseScale = $derived.by(() => {
		if (!naturalWidth || !naturalHeight) return 1;
		return Math.max(VIEWPORT_SIZE / naturalWidth, VIEWPORT_SIZE / naturalHeight);
	});

	const renderedWidth = $derived(naturalWidth * baseScale * zoom);
	const renderedHeight = $derived(naturalHeight * baseScale * zoom);

	function clampOffsets(x: number, y: number, currentZoom = zoom): { x: number; y: number } {
		if (!naturalWidth || !naturalHeight) return { x: 0, y: 0 };
		const w = naturalWidth * baseScale * currentZoom;
		const h = naturalHeight * baseScale * currentZoom;
		const maxX = Math.max(0, (w - VIEWPORT_SIZE) / 2);
		const maxY = Math.max(0, (h - VIEWPORT_SIZE) / 2);
		return {
			x: Math.min(maxX, Math.max(-maxX, x)),
			y: Math.min(maxY, Math.max(-maxY, y))
		};
	}

	$effect(() => {
		if (!file) {
			imageUrl = null;
			naturalWidth = 0;
			naturalHeight = 0;
			zoom = 1;
			offsetX = 0;
			offsetY = 0;
			return;
		}
		const url = URL.createObjectURL(file);
		imageUrl = url;
		zoom = 1;
		offsetX = 0;
		offsetY = 0;
		return () => {
			URL.revokeObjectURL(url);
		};
	});

	function handleImageLoad(e: Event) {
		const el = e.currentTarget as HTMLImageElement;
		naturalWidth = el.naturalWidth;
		naturalHeight = el.naturalHeight;
		zoom = 1;
		offsetX = 0;
		offsetY = 0;
	}

	function handlePointerDown(e: PointerEvent) {
		isDragging = true;
		dragStartX = e.clientX;
		dragStartY = e.clientY;
		startOffsetX = offsetX;
		startOffsetY = offsetY;
		(e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
	}

	function handlePointerMove(e: PointerEvent) {
		if (!isDragging) return;
		const dx = e.clientX - dragStartX;
		const dy = e.clientY - dragStartY;
		const clamped = clampOffsets(startOffsetX + dx, startOffsetY + dy);
		offsetX = clamped.x;
		offsetY = clamped.y;
	}

	function handlePointerUp(e: PointerEvent) {
		if (!isDragging) return;
		isDragging = false;
		try {
			(e.currentTarget as HTMLElement).releasePointerCapture(e.pointerId);
		} catch {}
	}

	function setZoomValue(nextZoom: number) {
		const clampedZoom = Math.min(3.5, Math.max(1, nextZoom));
		const ratio = clampedZoom / zoom;
		zoom = clampedZoom;
		const clamped = clampOffsets(offsetX * ratio, offsetY * ratio, clampedZoom);
		offsetX = clamped.x;
		offsetY = clamped.y;
	}

	function handleWheel(e: WheelEvent) {
		e.preventDefault();
		const delta = e.deltaY < 0 ? 0.12 : -0.12;
		setZoomValue(zoom + delta);
	}

	function resetTransform() {
		zoom = 1;
		offsetX = 0;
		offsetY = 0;
	}

	async function handleConfirm() {
		if (!imgEl || !naturalWidth || !naturalHeight || isExporting) return;
		isExporting = true;
		try {
			const totalScale = baseScale * zoom;
			// Visible crop box in natural image coordinates
			const cropWidth = VIEWPORT_SIZE / totalScale;
			const cropHeight = VIEWPORT_SIZE / totalScale;
			const centerX = naturalWidth / 2 - offsetX / totalScale;
			const centerY = naturalHeight / 2 - offsetY / totalScale;
			const sx = Math.max(0, Math.min(naturalWidth - cropWidth, centerX - cropWidth / 2));
			const sy = Math.max(0, Math.min(naturalHeight - cropHeight, centerY - cropHeight / 2));

			const outSize = Math.min(EXPORT_SIZE, Math.max(600, Math.round(cropWidth)));
			const canvas = document.createElement('canvas');
			canvas.width = outSize;
			canvas.height = outSize;
			const ctx = canvas.getContext('2d');
			if (!ctx) throw new Error('Canvas not supported');

			ctx.imageSmoothingEnabled = true;
			ctx.imageSmoothingQuality = 'high';
			ctx.drawImage(imgEl, sx, sy, cropWidth, cropHeight, 0, 0, outSize, outSize);

			const blob = await new Promise<Blob | null>((resolve) =>
				canvas.toBlob((b) => resolve(b), 'image/jpeg', 0.92)
			);
			if (!blob) throw new Error('Failed to export cropped cover');

			const croppedFile = new File([blob], 'cover.jpg', { type: 'image/jpeg' });
			onConfirm(croppedFile);
		} catch (err) {
			console.error('Cover crop export error:', err);
			if (file) onConfirm(file);
		} finally {
			isExporting = false;
		}
	}
</script>

{#if file && imageUrl}
	<div
		class="fixed inset-0 z-50 flex items-center justify-center bg-black/80 backdrop-blur-sm p-4"
		role="dialog"
		aria-modal="true"
		aria-label="Adjust Album Cover"
	>
		<div class="w-full max-w-md rounded-2xl border border-neutral-800 bg-neutral-900 shadow-2xl overflow-hidden">
			<!-- Header -->
			<div class="flex items-center justify-between px-5 py-3.5 border-b border-neutral-800 bg-neutral-950/60">
				<div>
					<h3 class="text-sm font-bold text-white">Adjust Album Cover</h3>
					<p class="text-[11px] text-neutral-400">Drag to reposition and zoom to frame</p>
				</div>
				<button
					type="button"
					onclick={onCancel}
					class="p-1.5 rounded-lg text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer"
					title="Cancel"
				>
					<X class="w-4 h-4" />
				</button>
			</div>

			<!-- Crop Viewport -->
			<div class="p-5 flex flex-col items-center gap-4">
				<div
					class="relative overflow-hidden rounded-xl border-2 border-emerald-500/70 bg-neutral-950 shadow-xl select-none touch-none {isDragging ? 'cursor-grabbing' : 'cursor-grab'}"
					style="width: {VIEWPORT_SIZE}px; height: {VIEWPORT_SIZE}px;"
					onpointerdown={handlePointerDown}
					onpointermove={handlePointerMove}
					onpointerup={handlePointerUp}
					onpointercancel={handlePointerUp}
					onwheel={handleWheel}
				>
					<img
						bind:this={imgEl}
						src={imageUrl}
						alt="Cover preview"
						onload={handleImageLoad}
						draggable="false"
						class="pointer-events-none select-none max-w-none absolute top-1/2 left-1/2"
						style="width: {renderedWidth}px; height: {renderedHeight}px; transform: translate(calc(-50% + {offsetX}px), calc(-50% + {offsetY}px));"
					/>

					<!-- Subtle 3x3 framing grid -->
					<div class="pointer-events-none absolute inset-0 grid grid-cols-3 grid-rows-3">
						{#each Array(9) as _}
							<div class="border border-white/10"></div>
						{/each}
					</div>

					<div class="pointer-events-none absolute bottom-2 right-2 flex items-center gap-1 rounded-md bg-black/70 px-2 py-0.5 text-[10px] font-medium text-neutral-200">
						<Move class="w-3 h-3 text-emerald-400" />
						<span>Drag</span>
					</div>
				</div>

				<!-- Zoom Controls -->
				<div class="w-full flex items-center gap-3 px-1">
					<button
						type="button"
						onclick={() => setZoomValue(zoom - 0.15)}
						class="p-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 text-neutral-300 transition cursor-pointer"
						title="Zoom Out"
					>
						<ZoomOut class="w-4 h-4" />
					</button>
					<input
						type="range"
						min="1"
						max="3.5"
						step="0.02"
						value={zoom}
						oninput={(e) => setZoomValue(parseFloat((e.currentTarget as HTMLInputElement).value))}
						class="flex-1 accent-emerald-500 cursor-pointer"
					/>
					<button
						type="button"
						onclick={() => setZoomValue(zoom + 0.15)}
						class="p-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 text-neutral-300 transition cursor-pointer"
						title="Zoom In"
					>
						<ZoomIn class="w-4 h-4" />
					</button>
					<button
						type="button"
						onclick={resetTransform}
						class="p-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 text-neutral-300 transition cursor-pointer"
						title="Reset Position & Zoom"
					>
						<RotateCcw class="w-4 h-4" />
					</button>
				</div>
			</div>

			<!-- Footer Actions -->
			<div class="flex items-center justify-end gap-2 px-5 py-3.5 border-t border-neutral-800 bg-neutral-950/60">
				<button
					type="button"
					onclick={onCancel}
					disabled={isExporting}
					class="px-3.5 py-2 rounded-xl bg-neutral-800 hover:bg-neutral-700 text-xs font-semibold text-neutral-200 transition cursor-pointer disabled:opacity-50"
				>
					Cancel
				</button>
				<button
					type="button"
					onclick={handleConfirm}
					disabled={isExporting || !naturalWidth}
					class="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-xs font-bold text-neutral-950 transition cursor-pointer disabled:opacity-50"
				>
					<Check class="w-4 h-4" />
					<span>{isExporting ? 'Saving...' : 'Save Cover'}</span>
				</button>
			</div>
		</div>
	</div>
{/if}
