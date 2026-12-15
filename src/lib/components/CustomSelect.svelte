<script lang="ts">
	import { onDestroy } from 'svelte';
	import { ChevronDown, Check } from '@lucide/svelte';

	export interface SelectOption {
		value: string | number;
		label: string;
		disabled?: boolean;
	}

	interface Props {
		value: string | number | null | undefined;
		options: SelectOption[];
		onchange?: (value: any) => void;
		disabled?: boolean;
		placeholder?: string;
		class?: string;
		title?: string;
		ariaLabel?: string;
		id?: string;
		name?: string;
		size?: 'xs' | 'sm' | 'md';
	}

	let {
		value = $bindable(),
		options,
		onchange,
		disabled = false,
		placeholder = 'Select...',
		class: className = '',
		title,
		ariaLabel,
		id,
		name,
		size = 'sm'
	}: Props = $props();

	let open = $state(false);
	let buttonEl = $state<HTMLButtonElement | null>(null);
	let menuEl = $state<HTMLDivElement | null>(null);
	let menuStyle = $state('');
	let activeIndex = $state(-1);

	const selectedOption = $derived(
		options.find((o) => String(o.value) === String(value ?? '')) || null
	);

	function portal(node: HTMLElement) {
		document.body.appendChild(node);
		return {
			destroy() {
				node.remove();
			}
		};
	}

	function updatePosition() {
		if (!buttonEl) return;
		const rect = buttonEl.getBoundingClientRect();
		const viewportH = window.innerHeight;
		const viewportW = window.innerWidth;
		const estMenuH = Math.min(options.length * 34 + 12, 260);
		const spaceBelow = viewportH - rect.bottom;
		const openUpward = spaceBelow < estMenuH + 12 && rect.top > estMenuH + 12;

		const minW = Math.max(rect.width, 130);
		const maxW = Math.min(Math.max(minW, 280), viewportW - 16);
		let left = rect.left;
		if (left + minW > viewportW - 8) {
			left = Math.max(8, viewportW - minW - 8);
		}

		if (openUpward) {
			const bottom = viewportH - rect.top + 4;
			menuStyle = `position: fixed; left: ${left}px; bottom: ${bottom}px; min-width: ${minW}px; max-width: ${maxW}px; z-index: 9999;`;
		} else {
			const top = rect.bottom + 4;
			menuStyle = `position: fixed; left: ${left}px; top: ${top}px; min-width: ${minW}px; max-width: ${maxW}px; z-index: 9999;`;
		}
	}

	function openMenu() {
		if (disabled) return;
		updatePosition();
		open = true;
		activeIndex = options.findIndex((o) => String(o.value) === String(value ?? ''));
		window.addEventListener('pointerdown', handleOutsidePointerDown, true);
		window.addEventListener('resize', closeMenu);
		window.addEventListener('scroll', handleWindowScroll, true);
	}

	function closeMenu() {
		open = false;
		window.removeEventListener('pointerdown', handleOutsidePointerDown, true);
		window.removeEventListener('resize', closeMenu);
		window.removeEventListener('scroll', handleWindowScroll, true);
	}

	function toggleMenu() {
		if (open) closeMenu();
		else openMenu();
	}

	function handleOutsidePointerDown(e: PointerEvent) {
		const target = e.target as Node | null;
		if (!target) return;
		if (buttonEl?.contains(target) || menuEl?.contains(target)) return;
		closeMenu();
	}

	function handleWindowScroll(e: Event) {
		const target = e.target as Node | null;
		if (target && menuEl?.contains(target)) return;
		closeMenu();
	}

	function selectOption(opt: SelectOption) {
		if (opt.disabled) return;
		value = opt.value;
		onchange?.(opt.value);
		closeMenu();
		buttonEl?.focus();
	}

	function handleKeyDown(e: KeyboardEvent) {
		if (disabled) return;
		if (e.key === 'Escape') {
			if (open) {
				e.preventDefault();
				e.stopPropagation();
				closeMenu();
				buttonEl?.focus();
			}
			return;
		}
		if (e.key === 'ArrowDown') {
			e.preventDefault();
			if (!open) {
				openMenu();
				return;
			}
			for (let i = 1; i <= options.length; i++) {
				const next = (activeIndex + i) % options.length;
				if (!options[next]?.disabled) {
					activeIndex = next;
					break;
				}
			}
			return;
		}
		if (e.key === 'ArrowUp') {
			e.preventDefault();
			if (!open) {
				openMenu();
				return;
			}
			for (let i = 1; i <= options.length; i++) {
				const prev = (activeIndex - i + options.length) % options.length;
				if (!options[prev]?.disabled) {
					activeIndex = prev;
					break;
				}
			}
			return;
		}
		if (e.key === 'Enter' || e.key === ' ') {
			if (open && activeIndex >= 0 && options[activeIndex]) {
				e.preventDefault();
				selectOption(options[activeIndex]);
			} else if (!open) {
				e.preventDefault();
				openMenu();
			}
		}
	}

	onDestroy(() => {
		if (typeof window !== 'undefined') {
			window.removeEventListener('pointerdown', handleOutsidePointerDown, true);
			window.removeEventListener('resize', closeMenu);
			window.removeEventListener('scroll', handleWindowScroll, true);
		}
	});

	const sizeClasses = $derived(
		size === 'xs'
			? 'px-2 py-1 text-[11px] rounded-lg gap-1.5'
			: size === 'md'
				? 'px-3.5 py-2.5 text-sm rounded-xl gap-2'
				: 'px-3 py-1.5 text-xs rounded-xl gap-2'
	);
</script>

{#if name}
	<input type="hidden" {name} value={value ?? ''} />
{/if}

<button
	bind:this={buttonEl}
	type="button"
	{id}
	{title}
	{disabled}
	aria-label={ariaLabel}
	aria-haspopup="listbox"
	aria-expanded={open}
	onclick={toggleMenu}
	onkeydown={handleKeyDown}
	class="inline-flex items-center justify-between border border-neutral-800 bg-neutral-950 text-neutral-100 hover:border-neutral-700 hover:bg-neutral-900 focus:outline-none focus:border-emerald-500 focus:ring-1 focus:ring-emerald-500/40 transition cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed select-none {sizeClasses} {className}"
>
	<span class="truncate text-left">
		{selectedOption ? selectedOption.label : placeholder}
	</span>
	<ChevronDown
		class="w-3.5 h-3.5 shrink-0 opacity-70 transition-transform duration-150 {open ? 'rotate-180 text-emerald-400 opacity-100' : ''}"
	/>
</button>

{#if open}
	<div
		use:portal
		bind:this={menuEl}
		role="listbox"
		tabindex="-1"
		style={menuStyle}
		onkeydown={handleKeyDown}
		class="rounded-xl border border-neutral-700/90 bg-neutral-900/95 backdrop-blur-xl shadow-2xl shadow-black/70 p-1 max-h-64 overflow-y-auto"
	>
		{#each options as opt, idx (opt.value)}
			{@const isSelected = String(opt.value) === String(value ?? '')}
			{@const isHighlighted = idx === activeIndex}
			<button
				type="button"
				role="option"
				aria-selected={isSelected}
				disabled={opt.disabled}
				onmouseenter={() => (activeIndex = idx)}
				onclick={() => selectOption(opt)}
				class="w-full flex items-center justify-between gap-2 px-2.5 py-1.5 rounded-lg text-xs text-left transition cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed {isSelected
					? 'bg-emerald-500/20 text-emerald-300 font-semibold'
					: isHighlighted
						? 'bg-neutral-800 text-white'
						: 'text-neutral-200 hover:bg-neutral-800 hover:text-white'}"
			>
				<span class="truncate">{opt.label}</span>
				{#if isSelected}
					<Check class="w-3.5 h-3.5 text-emerald-400 shrink-0" />
				{/if}
			</button>
		{/each}
	</div>
{/if}
