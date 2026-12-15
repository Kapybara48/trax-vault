<script lang="ts">
	interface Props {
		class?: string;
	}

	let { class: className = 'h-full w-full' }: Props = $props();
</script>

<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 128 128" class={className} aria-hidden="true">
	<defs>
		<linearGradient id="tvLogoBgGrad" x1="0%" y1="0%" x2="100%" y2="100%">
			<stop offset="0%" stop-color="var(--tv-accent-900)" />
			<stop offset="50%" stop-color="var(--tv-accent-950)" />
			<stop offset="100%" stop-color="var(--tv-neutral-950)" />
		</linearGradient>
		<linearGradient id="tvLogoAccentGrad" x1="0%" y1="0%" x2="100%" y2="100%">
			<stop offset="0%" stop-color="var(--tv-accent-400)" />
			<stop offset="50%" stop-color="var(--tv-accent-500)" />
			<stop offset="100%" stop-color="var(--tv-accent-600)" />
		</linearGradient>
		<filter id="tvLogoGlow" x="-20%" y="-20%" width="140%" height="140%">
			<feGaussianBlur stdDeviation="3" result="blur" />
			<feComposite in="SourceGraphic" in2="blur" operator="over" />
		</filter>
	</defs>

	<!-- Background rounded squircle -->
	<rect
		x="4"
		y="4"
		width="120"
		height="120"
		rx="30"
		fill="url(#tvLogoBgGrad)"
		stroke="var(--tv-accent-500)"
		stroke-width="2.5"
		stroke-opacity="0.5"
	/>

	<!-- Outer Vinyl Rim -->
	<circle cx="64" cy="64" r="50" fill="var(--tv-neutral-950)" stroke="var(--tv-accent-800)" stroke-width="2" />

	<!-- Grooves -->
	<circle cx="64" cy="64" r="44" fill="none" stroke="var(--tv-accent-700)" stroke-width="1" stroke-opacity="0.5" stroke-dasharray="4,2" />
	<circle cx="64" cy="64" r="38" fill="none" stroke="var(--tv-accent-600)" stroke-width="1.2" stroke-opacity="0.6" />
	<circle cx="64" cy="64" r="32" fill="none" stroke="var(--tv-accent-700)" stroke-width="1" stroke-opacity="0.4" stroke-dasharray="6,3" />

	<!-- Vault Outer Gear / Cog Dial -->
	<circle cx="64" cy="64" r="25" fill="var(--tv-accent-900)" stroke="var(--tv-accent-400)" stroke-width="2.5" filter="url(#tvLogoGlow)" />

	<!-- Dial Notches -->
	<circle cx="64" cy="42" r="2" fill="var(--tv-accent-300)" />
	<circle cx="86" cy="64" r="2" fill="var(--tv-accent-300)" />
	<circle cx="64" cy="86" r="2" fill="var(--tv-accent-300)" />
	<circle cx="42" cy="64" r="2" fill="var(--tv-accent-300)" />
	<circle cx="79.5" cy="48.5" r="1.5" fill="var(--tv-accent-400)" />
	<circle cx="79.5" cy="79.5" r="1.5" fill="var(--tv-accent-400)" />
	<circle cx="48.5" cy="79.5" r="1.5" fill="var(--tv-accent-400)" />
	<circle cx="48.5" cy="48.5" r="1.5" fill="var(--tv-accent-400)" />

	<!-- Center Vault Handle / Spindle -->
	<circle cx="64" cy="64" r="12" fill="url(#tvLogoAccentGrad)" stroke="var(--tv-accent-200)" stroke-width="1.5" />
	<circle cx="64" cy="64" r="4.5" fill="var(--tv-accent-950)" stroke="var(--tv-accent-300)" stroke-width="1" />

	<!-- Handle spoke accents -->
	<line x1="64" y1="53" x2="64" y2="47" stroke="var(--tv-accent-400)" stroke-width="2.5" stroke-linecap="round" />
	<line x1="75" y1="64" x2="81" y2="64" stroke="var(--tv-accent-400)" stroke-width="2.5" stroke-linecap="round" />
	<line x1="64" y1="75" x2="64" y2="81" stroke="var(--tv-accent-400)" stroke-width="2.5" stroke-linecap="round" />
	<line x1="53" y1="64" x2="47" y2="64" stroke="var(--tv-accent-400)" stroke-width="2.5" stroke-linecap="round" />
</svg>
