export type AccentPreset =
	| 'emerald'
	| 'cyan'
	| 'violet'
	| 'rose'
	| 'amber'
	| 'blue'
	| 'mono'
	| 'tokyonight'
	| 'mauve'
	| 'dracula'
	| 'frost'
	| 'gruvbox'
	| 'rosepine';
export type SurfacePreset =
	| 'obsidian'
	| 'oled'
	| 'midnight'
	| 'charcoal'
	| 'tokyonight'
	| 'catppuccin'
	| 'dracula'
	| 'nord'
	| 'gruvbox'
	| 'rosepine'
	| 'kanagawa';
export type RadiusPreset = 'none' | 'sharp' | 'compact' | 'default' | 'soft';
export type BlurPreset = 'full' | 'subtle' | 'none';
export type ScalePreset = 'compact' | 'default' | 'large';

export interface ThemeConfig {
	accent: AccentPreset;
	surface: SurfacePreset;
	radius: RadiusPreset;
	blur: BlurPreset;
	scale: ScalePreset;
}

const STORAGE_KEY = 'traxvault_theme_v1';
const VARS_STORAGE_KEY = 'traxvault_theme_vars_v1';

export const DEFAULT_THEME: ThemeConfig = {
	accent: 'emerald',
	surface: 'obsidian',
	radius: 'default',
	blur: 'full',
	scale: 'default'
};

export const ACCENT_PRESETS: Record<
	AccentPreset,
	{
		label: string;
		swatch: string;
		vars: Record<string, string>;
	}
> = {
	emerald: {
		label: 'Emerald',
		swatch: '#10b981',
		vars: {
			'--tv-accent-200': '#a7f3d0',
			'--tv-accent-300': '#6ee7b7',
			'--tv-accent-400': '#34d399',
			'--tv-accent-500': '#10b981',
			'--tv-accent-600': '#059669',
			'--tv-accent-700': '#047857',
			'--tv-accent-800': '#065f46',
			'--tv-accent-900': '#064e3b',
			'--tv-accent-950': '#022c22',
			'--tv-accent2-300': '#5eead4',
			'--tv-accent2-400': '#2dd4bf',
			'--tv-accent2-500': '#14b8a6',
			'--tv-accent2-600': '#0d9488',
			'--tv-accent2-950': '#042f2e'
		}
	},
	cyan: {
		label: 'Cyan',
		swatch: '#06b6d4',
		vars: {
			'--tv-accent-200': '#a5f3fc',
			'--tv-accent-300': '#67e8f9',
			'--tv-accent-400': '#22d3ee',
			'--tv-accent-500': '#06b6d4',
			'--tv-accent-600': '#0891b2',
			'--tv-accent-700': '#0e7490',
			'--tv-accent-800': '#155e75',
			'--tv-accent-900': '#164e63',
			'--tv-accent-950': '#083344',
			'--tv-accent2-300': '#7dd3fc',
			'--tv-accent2-400': '#38bdf8',
			'--tv-accent2-500': '#0ea5e9',
			'--tv-accent2-600': '#0284c7',
			'--tv-accent2-950': '#082f49'
		}
	},
	violet: {
		label: 'Violet',
		swatch: '#8b5cf6',
		vars: {
			'--tv-accent-200': '#ddd6fe',
			'--tv-accent-300': '#c4b5fd',
			'--tv-accent-400': '#a78bfa',
			'--tv-accent-500': '#8b5cf6',
			'--tv-accent-600': '#7c3aed',
			'--tv-accent-700': '#6d28d9',
			'--tv-accent-800': '#5b21b6',
			'--tv-accent-900': '#4c1d95',
			'--tv-accent-950': '#2e1065',
			'--tv-accent2-300': '#f0abfc',
			'--tv-accent2-400': '#e879f9',
			'--tv-accent2-500': '#d946ef',
			'--tv-accent2-600': '#c026d3',
			'--tv-accent2-950': '#4a044e'
		}
	},
	rose: {
		label: 'Rose',
		swatch: '#f43f5e',
		vars: {
			'--tv-accent-200': '#fecdd3',
			'--tv-accent-300': '#fda4af',
			'--tv-accent-400': '#fb7185',
			'--tv-accent-500': '#f43f5e',
			'--tv-accent-600': '#e11d48',
			'--tv-accent-700': '#be123c',
			'--tv-accent-800': '#9f1239',
			'--tv-accent-900': '#881337',
			'--tv-accent-950': '#4c0519',
			'--tv-accent2-300': '#f9a8d4',
			'--tv-accent2-400': '#f472b6',
			'--tv-accent2-500': '#ec4899',
			'--tv-accent2-600': '#db2777',
			'--tv-accent2-950': '#500724'
		}
	},
	amber: {
		label: 'Amber',
		swatch: '#f59e0b',
		vars: {
			'--tv-accent-200': '#fde68a',
			'--tv-accent-300': '#fcd34d',
			'--tv-accent-400': '#fbbf24',
			'--tv-accent-500': '#f59e0b',
			'--tv-accent-600': '#d97706',
			'--tv-accent-700': '#b45309',
			'--tv-accent-800': '#92400e',
			'--tv-accent-900': '#78350f',
			'--tv-accent-950': '#451a03',
			'--tv-accent2-300': '#fdba74',
			'--tv-accent2-400': '#fb923c',
			'--tv-accent2-500': '#f97316',
			'--tv-accent2-600': '#ea580c',
			'--tv-accent2-950': '#431407'
		}
	},
	blue: {
		label: 'Blue',
		swatch: '#3b82f6',
		vars: {
			'--tv-accent-200': '#bfdbfe',
			'--tv-accent-300': '#93c5fd',
			'--tv-accent-400': '#60a5fa',
			'--tv-accent-500': '#3b82f6',
			'--tv-accent-600': '#2563eb',
			'--tv-accent-700': '#1d4ed8',
			'--tv-accent-800': '#1e40af',
			'--tv-accent-900': '#1e3a8a',
			'--tv-accent-950': '#172554',
			'--tv-accent2-300': '#a5b4fc',
			'--tv-accent2-400': '#818cf8',
			'--tv-accent2-500': '#6366f1',
			'--tv-accent2-600': '#4f46e5',
			'--tv-accent2-950': '#1e1b4b'
		}
	},
	mono: {
		label: 'Monochrome',
		swatch: '#e5e5e5',
		vars: {
			'--tv-accent-200': '#fafafa',
			'--tv-accent-300': '#f5f5f5',
			'--tv-accent-400': '#e5e5e5',
			'--tv-accent-500': '#d4d4d4',
			'--tv-accent-600': '#a3a3a3',
			'--tv-accent-700': '#737373',
			'--tv-accent-800': '#525252',
			'--tv-accent-900': '#404040',
			'--tv-accent-950': '#262626',
			'--tv-accent2-300': '#e5e5e5',
			'--tv-accent2-400': '#d4d4d4',
			'--tv-accent2-500': '#a3a3a3',
			'--tv-accent2-600': '#737373',
			'--tv-accent2-950': '#171717'
		}
	},
	tokyonight: {
		label: 'Tokyo Blue',
		swatch: '#7aa2f7',
		vars: {
			'--tv-accent-200': '#c0d6ff',
			'--tv-accent-300': '#9eceff',
			'--tv-accent-400': '#7aa2f7',
			'--tv-accent-500': '#5a87e8',
			'--tv-accent-600': '#3d6ad6',
			'--tv-accent-700': '#2f52b0',
			'--tv-accent-800': '#26418a',
			'--tv-accent-900': '#1f336b',
			'--tv-accent-950': '#152145',
			'--tv-accent2-300': '#d3b8ff',
			'--tv-accent2-400': '#bb9af7',
			'--tv-accent2-500': '#9d7cd8',
			'--tv-accent2-600': '#7e5ec0',
			'--tv-accent2-950': '#251a40'
		}
	},
	mauve: {
		label: 'Catppuccin Mauve',
		swatch: '#cba6f7',
		vars: {
			'--tv-accent-200': '#ead8ff',
			'--tv-accent-300': '#dbbfff',
			'--tv-accent-400': '#cba6f7',
			'--tv-accent-500': '#b487ee',
			'--tv-accent-600': '#9866dc',
			'--tv-accent-700': '#7c4dc0',
			'--tv-accent-800': '#613c99',
			'--tv-accent-900': '#492d75',
			'--tv-accent-950': '#291a45',
			'--tv-accent2-300': '#f9d6ee',
			'--tv-accent2-400': '#f5c2e7',
			'--tv-accent2-500': '#e69cd2',
			'--tv-accent2-600': '#cc78b6',
			'--tv-accent2-950': '#3d1d36'
		}
	},
	dracula: {
		label: 'Dracula Purple',
		swatch: '#bd93f9',
		vars: {
			'--tv-accent-200': '#e2d1ff',
			'--tv-accent-300': '#d0b4ff',
			'--tv-accent-400': '#bd93f9',
			'--tv-accent-500': '#a472f2',
			'--tv-accent-600': '#8b54e0',
			'--tv-accent-700': '#703ec0',
			'--tv-accent-800': '#583099',
			'--tv-accent-900': '#422473',
			'--tv-accent-950': '#271545',
			'--tv-accent2-300': '#ffa8dc',
			'--tv-accent2-400': '#ff79c6',
			'--tv-accent2-500': '#f056b0',
			'--tv-accent2-600': '#d43c96',
			'--tv-accent2-950': '#451232'
		}
	},
	frost: {
		label: 'Nord Frost',
		swatch: '#88c0d0',
		vars: {
			'--tv-accent-200': '#cde6ed',
			'--tv-accent-300': '#a8d4e0',
			'--tv-accent-400': '#88c0d0',
			'--tv-accent-500': '#6ca9bc',
			'--tv-accent-600': '#528ea2',
			'--tv-accent-700': '#427385',
			'--tv-accent-800': '#355c6b',
			'--tv-accent-900': '#2a4854',
			'--tv-accent-950': '#1a2d36',
			'--tv-accent2-300': '#a3bed9',
			'--tv-accent2-400': '#81a1c1',
			'--tv-accent2-500': '#5e81ac',
			'--tv-accent2-600': '#4c6c94',
			'--tv-accent2-950': '#1c2838'
		}
	},
	gruvbox: {
		label: 'Gruvbox Gold',
		swatch: '#fabd2f',
		vars: {
			'--tv-accent-200': '#fde29b',
			'--tv-accent-300': '#fcd066',
			'--tv-accent-400': '#fabd2f',
			'--tv-accent-500': '#e5a41e',
			'--tv-accent-600': '#c78814',
			'--tv-accent-700': '#a16b0e',
			'--tv-accent-800': '#7d520b',
			'--tv-accent-900': '#5e3d08',
			'--tv-accent-950': '#382305',
			'--tv-accent2-300': '#ffa866',
			'--tv-accent2-400': '#fe8019',
			'--tv-accent2-500': '#e06710',
			'--tv-accent2-600': '#bd520b',
			'--tv-accent2-950': '#3d1904'
		}
	},
	rosepine: {
		label: 'Rosé Pine',
		swatch: '#ebbcba',
		vars: {
			'--tv-accent-200': '#f7dedd',
			'--tv-accent-300': '#f1cdcb',
			'--tv-accent-400': '#ebbcba',
			'--tv-accent-500': '#d99e9b',
			'--tv-accent-600': '#bf7d7a',
			'--tv-accent-700': '#9c605d',
			'--tv-accent-800': '#7a4947',
			'--tv-accent-900': '#5c3634',
			'--tv-accent-950': '#382020',
			'--tv-accent2-300': '#d8c5f0',
			'--tv-accent2-400': '#c4a7e7',
			'--tv-accent2-500': '#a885d6',
			'--tv-accent2-600': '#8966b8',
			'--tv-accent2-950': '#2b1e3d'
		}
	}
};

export const SURFACE_PRESETS: Record<
	SurfacePreset,
	{
		label: string;
		swatch: string;
		vars: Record<string, string>;
	}
> = {
	obsidian: {
		label: 'Obsidian',
		swatch: '#0a0a0a',
		vars: {
			'--tv-neutral-100': '#f5f5f5',
			'--tv-neutral-200': '#e5e5e5',
			'--tv-neutral-300': '#d4d4d4',
			'--tv-neutral-400': '#a3a3a3',
			'--tv-neutral-500': '#737373',
			'--tv-neutral-600': '#525252',
			'--tv-neutral-700': '#404040',
			'--tv-neutral-800': '#262626',
			'--tv-neutral-900': '#171717',
			'--tv-neutral-950': '#0a0a0a'
		}
	},
	oled: {
		label: 'OLED Black',
		swatch: '#000000',
		vars: {
			'--tv-neutral-100': '#fafafa',
			'--tv-neutral-200': '#e5e5e5',
			'--tv-neutral-300': '#d4d4d4',
			'--tv-neutral-400': '#999999',
			'--tv-neutral-500': '#666666',
			'--tv-neutral-600': '#404040',
			'--tv-neutral-700': '#262626',
			'--tv-neutral-800': '#1a1a1a',
			'--tv-neutral-900': '#0c0c0c',
			'--tv-neutral-950': '#000000'
		}
	},
	midnight: {
		label: 'Midnight Slate',
		swatch: '#090e1a',
		vars: {
			'--tv-neutral-100': '#f1f5f9',
			'--tv-neutral-200': '#e2e8f0',
			'--tv-neutral-300': '#cbd5e1',
			'--tv-neutral-400': '#94a3b8',
			'--tv-neutral-500': '#64748b',
			'--tv-neutral-600': '#475569',
			'--tv-neutral-700': '#334155',
			'--tv-neutral-800': '#1e293b',
			'--tv-neutral-900': '#0f172a',
			'--tv-neutral-950': '#070b14'
		}
	},
	charcoal: {
		label: 'Warm Charcoal',
		swatch: '#141210',
		vars: {
			'--tv-neutral-100': '#f5f5f4',
			'--tv-neutral-200': '#e7e5e4',
			'--tv-neutral-300': '#d6d3d1',
			'--tv-neutral-400': '#a8a29e',
			'--tv-neutral-500': '#78716c',
			'--tv-neutral-600': '#57534e',
			'--tv-neutral-700': '#44403c',
			'--tv-neutral-800': '#292524',
			'--tv-neutral-900': '#1c1917',
			'--tv-neutral-950': '#110f0d'
		}
	},
	tokyonight: {
		label: 'Tokyo Night',
		swatch: '#1a1b26',
		vars: {
			'--tv-neutral-100': '#dce3ff',
			'--tv-neutral-200': '#c0caf5',
			'--tv-neutral-300': '#a9b1d6',
			'--tv-neutral-400': '#787c99',
			'--tv-neutral-500': '#565f89',
			'--tv-neutral-600': '#414868',
			'--tv-neutral-700': '#2f3549',
			'--tv-neutral-800': '#24283b',
			'--tv-neutral-900': '#1a1b26',
			'--tv-neutral-950': '#13141c'
		}
	},
	catppuccin: {
		label: 'Catppuccin Mocha',
		swatch: '#1e1e2e',
		vars: {
			'--tv-neutral-100': '#e2e8ff',
			'--tv-neutral-200': '#cdd6f4',
			'--tv-neutral-300': '#bac2de',
			'--tv-neutral-400': '#a6adc8',
			'--tv-neutral-500': '#7f849c',
			'--tv-neutral-600': '#585b70',
			'--tv-neutral-700': '#45475a',
			'--tv-neutral-800': '#313244',
			'--tv-neutral-900': '#1e1e2e',
			'--tv-neutral-950': '#11111b'
		}
	},
	dracula: {
		label: 'Dracula',
		swatch: '#282a36',
		vars: {
			'--tv-neutral-100': '#f8f8f2',
			'--tv-neutral-200': '#e8e8e2',
			'--tv-neutral-300': '#cbcce0',
			'--tv-neutral-400': '#9ca2c2',
			'--tv-neutral-500': '#6272a4',
			'--tv-neutral-600': '#4d5370',
			'--tv-neutral-700': '#44475a',
			'--tv-neutral-800': '#343746',
			'--tv-neutral-900': '#282a36',
			'--tv-neutral-950': '#191a21'
		}
	},
	nord: {
		label: 'Nord',
		swatch: '#2e3440',
		vars: {
			'--tv-neutral-100': '#eceff4',
			'--tv-neutral-200': '#e5e9f0',
			'--tv-neutral-300': '#d8dee9',
			'--tv-neutral-400': '#9aa5b8',
			'--tv-neutral-500': '#6b778d',
			'--tv-neutral-600': '#4c566a',
			'--tv-neutral-700': '#434c5e',
			'--tv-neutral-800': '#3b4252',
			'--tv-neutral-900': '#2e3440',
			'--tv-neutral-950': '#20252e'
		}
	},
	gruvbox: {
		label: 'Gruvbox Dark',
		swatch: '#282828',
		vars: {
			'--tv-neutral-100': '#fbf1c7',
			'--tv-neutral-200': '#ebdbb2',
			'--tv-neutral-300': '#d5c4a1',
			'--tv-neutral-400': '#a89984',
			'--tv-neutral-500': '#7c6f64',
			'--tv-neutral-600': '#665c54',
			'--tv-neutral-700': '#504945',
			'--tv-neutral-800': '#3c3836',
			'--tv-neutral-900': '#282828',
			'--tv-neutral-950': '#1d2021'
		}
	},
	rosepine: {
		label: 'Rosé Pine',
		swatch: '#191724',
		vars: {
			'--tv-neutral-100': '#f0eefc',
			'--tv-neutral-200': '#e0def4',
			'--tv-neutral-300': '#c4c0db',
			'--tv-neutral-400': '#908caa',
			'--tv-neutral-500': '#6e6a86',
			'--tv-neutral-600': '#524f67',
			'--tv-neutral-700': '#403d52',
			'--tv-neutral-800': '#26233a',
			'--tv-neutral-900': '#1f1d2e',
			'--tv-neutral-950': '#14121d'
		}
	},
	kanagawa: {
		label: 'Kanagawa',
		swatch: '#1f1f28',
		vars: {
			'--tv-neutral-100': '#eae5cc',
			'--tv-neutral-200': '#dcd7ba',
			'--tv-neutral-300': '#c8c093',
			'--tv-neutral-400': '#9e9b84',
			'--tv-neutral-500': '#727169',
			'--tv-neutral-600': '#54546d',
			'--tv-neutral-700': '#363646',
			'--tv-neutral-800': '#2a2a37',
			'--tv-neutral-900': '#1f1f28',
			'--tv-neutral-950': '#16161d'
		}
	}
};

export interface ThemePresetBundle {
	id: string;
	label: string;
	surface: SurfacePreset;
	accent: AccentPreset;
}

export const THEME_PRESETS: ThemePresetBundle[] = [
	{ id: 'default', label: 'Trax Default', surface: 'obsidian', accent: 'emerald' },
	{ id: 'tokyonight', label: 'Tokyo Night', surface: 'tokyonight', accent: 'tokyonight' },
	{ id: 'catppuccin', label: 'Catppuccin Mocha', surface: 'catppuccin', accent: 'mauve' },
	{ id: 'dracula', label: 'Dracula', surface: 'dracula', accent: 'dracula' },
	{ id: 'nord', label: 'Nord', surface: 'nord', accent: 'frost' },
	{ id: 'gruvbox', label: 'Gruvbox', surface: 'gruvbox', accent: 'gruvbox' },
	{ id: 'rosepine', label: 'Rosé Pine', surface: 'rosepine', accent: 'rosepine' },
	{ id: 'kanagawa', label: 'Kanagawa', surface: 'kanagawa', accent: 'amber' }
];

export const RADIUS_PRESETS: Record<RadiusPreset, { label: string; vars: Record<string, string> }> = {
	none: {
		label: 'None (0px)',
		vars: {
			'--tv-radius-sm': '0px',
			'--tv-radius-md': '0px',
			'--tv-radius-lg': '0px',
			'--tv-radius-xl': '0px',
			'--tv-radius-2xl': '0px',
			'--tv-radius-3xl': '0px'
		}
	},
	sharp: {
		label: 'Sharp',
		vars: {
			'--tv-radius-sm': '0px',
			'--tv-radius-md': '2px',
			'--tv-radius-lg': '3px',
			'--tv-radius-xl': '4px',
			'--tv-radius-2xl': '5px',
			'--tv-radius-3xl': '6px'
		}
	},
	compact: {
		label: 'Crisp',
		vars: {
			'--tv-radius-sm': '0.15rem',
			'--tv-radius-md': '0.25rem',
			'--tv-radius-lg': '0.35rem',
			'--tv-radius-xl': '0.5rem',
			'--tv-radius-2xl': '0.65rem',
			'--tv-radius-3xl': '0.85rem'
		}
	},
	default: {
		label: 'Default',
		vars: {
			'--tv-radius-sm': '0.25rem',
			'--tv-radius-md': '0.375rem',
			'--tv-radius-lg': '0.5rem',
			'--tv-radius-xl': '0.75rem',
			'--tv-radius-2xl': '1rem',
			'--tv-radius-3xl': '1.5rem'
		}
	},
	soft: {
		label: 'Soft',
		vars: {
			'--tv-radius-sm': '0.4rem',
			'--tv-radius-md': '0.6rem',
			'--tv-radius-lg': '0.85rem',
			'--tv-radius-xl': '1.15rem',
			'--tv-radius-2xl': '1.5rem',
			'--tv-radius-3xl': '2rem'
		}
	}
};

export const BLUR_PRESETS: Record<BlurPreset, { label: string; vars: Record<string, string> }> = {
	full: {
		label: 'Full Glass',
		vars: {
			'--tv-blur-sm': '4px',
			'--tv-blur-md': '12px',
			'--tv-blur-lg': '16px',
			'--tv-blur-xl': '24px',
			'--tv-blur-2xl': '40px'
		}
	},
	subtle: {
		label: 'Subtle',
		vars: {
			'--tv-blur-sm': '2px',
			'--tv-blur-md': '6px',
			'--tv-blur-lg': '8px',
			'--tv-blur-xl': '10px',
			'--tv-blur-2xl': '14px'
		}
	},
	none: {
		label: 'Solid (No Blur)',
		vars: {
			'--tv-blur-sm': '0px',
			'--tv-blur-md': '0px',
			'--tv-blur-lg': '0px',
			'--tv-blur-xl': '0px',
			'--tv-blur-2xl': '0px'
		}
	}
};

export const SCALE_PRESETS: Record<ScalePreset, { label: string; fontSize: string }> = {
	compact: { label: 'Compact', fontSize: '14.5px' },
	default: { label: 'Default', fontSize: '16px' },
	large: { label: 'Comfortable', fontSize: '17.5px' }
};

function updateFavicon(accentVars: Record<string, string>, surfaceVars: Record<string, string>) {
	if (typeof document === 'undefined') return;
	const a200 = accentVars['--tv-accent-200'];
	const a300 = accentVars['--tv-accent-300'];
	const a400 = accentVars['--tv-accent-400'];
	const a500 = accentVars['--tv-accent-500'];
	const a600 = accentVars['--tv-accent-600'];
	const a700 = accentVars['--tv-accent-700'];
	const a800 = accentVars['--tv-accent-800'];
	const a900 = accentVars['--tv-accent-900'];
	const a950 = accentVars['--tv-accent-950'];
	const n950 = surfaceVars['--tv-neutral-950'];

	const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 128 128"><defs><linearGradient id="bg" x1="0%" y1="0%" x2="100%" y2="100%"><stop offset="0%" stop-color="${a900}"/><stop offset="50%" stop-color="${a950}"/><stop offset="100%" stop-color="${n950}"/></linearGradient><linearGradient id="fg" x1="0%" y1="0%" x2="100%" y2="100%"><stop offset="0%" stop-color="${a400}"/><stop offset="50%" stop-color="${a500}"/><stop offset="100%" stop-color="${a600}"/></linearGradient></defs><rect x="4" y="4" width="120" height="120" rx="30" fill="url(#bg)" stroke="${a500}" stroke-width="2.5" stroke-opacity="0.5"/><circle cx="64" cy="64" r="50" fill="${n950}" stroke="${a800}" stroke-width="2"/><circle cx="64" cy="64" r="44" fill="none" stroke="${a700}" stroke-width="1" stroke-opacity="0.5" stroke-dasharray="4,2"/><circle cx="64" cy="64" r="38" fill="none" stroke="${a600}" stroke-width="1.2" stroke-opacity="0.6"/><circle cx="64" cy="64" r="32" fill="none" stroke="${a700}" stroke-width="1" stroke-opacity="0.4" stroke-dasharray="6,3"/><circle cx="64" cy="64" r="25" fill="${a900}" stroke="${a400}" stroke-width="2.5"/><circle cx="64" cy="42" r="2" fill="${a300}"/><circle cx="86" cy="64" r="2" fill="${a300}"/><circle cx="64" cy="86" r="2" fill="${a300}"/><circle cx="42" cy="64" r="2" fill="${a300}"/><circle cx="64" cy="64" r="12" fill="url(#fg)" stroke="${a200}" stroke-width="1.5"/><circle cx="64" cy="64" r="4.5" fill="${a950}" stroke="${a300}" stroke-width="1"/><line x1="64" y1="53" x2="64" y2="47" stroke="${a400}" stroke-width="2.5" stroke-linecap="round"/><line x1="75" y1="64" x2="81" y2="64" stroke="${a400}" stroke-width="2.5" stroke-linecap="round"/><line x1="64" y1="75" x2="64" y2="81" stroke="${a400}" stroke-width="2.5" stroke-linecap="round"/><line x1="53" y1="64" x2="47" y2="64" stroke="${a400}" stroke-width="2.5" stroke-linecap="round"/></svg>`;

	let link = document.querySelector<HTMLLinkElement>('link[rel="icon"]');
	if (!link) {
		link = document.createElement('link');
		link.rel = 'icon';
		link.type = 'image/svg+xml';
		document.head.appendChild(link);
	}
	link.href = `data:image/svg+xml,${encodeURIComponent(svg)}`;
}

function applyToDom(cfg: ThemeConfig) {
	if (typeof document === 'undefined') return;
	const root = document.documentElement.style;
	const accentVars = ACCENT_PRESETS[cfg.accent]?.vars || ACCENT_PRESETS.emerald.vars;
	const surfaceVars = SURFACE_PRESETS[cfg.surface]?.vars || SURFACE_PRESETS.obsidian.vars;
	const radiusVars = RADIUS_PRESETS[cfg.radius]?.vars || RADIUS_PRESETS.default.vars;
	const blurVars = BLUR_PRESETS[cfg.blur]?.vars || BLUR_PRESETS.full.vars;
	const scale = SCALE_PRESETS[cfg.scale]?.fontSize || '16px';

	const allVars: Record<string, string> = {
		...accentVars,
		...surfaceVars,
		...radiusVars,
		...blurVars,
		'--tv-font-size': scale
	};

	for (const [k, v] of Object.entries(allVars)) {
		root.setProperty(k, v);
	}

	const themeColorMeta = document.querySelector('meta[name="theme-color"]');
	if (themeColorMeta && surfaceVars['--tv-neutral-950']) {
		themeColorMeta.setAttribute('content', surfaceVars['--tv-neutral-950']);
	}

	try {
		localStorage.setItem(VARS_STORAGE_KEY, JSON.stringify(allVars));
	} catch {}

	updateFavicon(accentVars, surfaceVars);
}

class ThemeStore {
	config = $state<ThemeConfig>({ ...DEFAULT_THEME });
	initialized = false;

	init() {
		if (this.initialized || typeof localStorage === 'undefined') return;
		this.initialized = true;
		try {
			const raw = localStorage.getItem(STORAGE_KEY);
			if (raw) {
				const parsed = JSON.parse(raw);
				this.config = {
					accent: parsed.accent in ACCENT_PRESETS ? parsed.accent : DEFAULT_THEME.accent,
					surface: parsed.surface in SURFACE_PRESETS ? parsed.surface : DEFAULT_THEME.surface,
					radius: parsed.radius in RADIUS_PRESETS ? parsed.radius : DEFAULT_THEME.radius,
					blur: parsed.blur in BLUR_PRESETS ? parsed.blur : DEFAULT_THEME.blur,
					scale: parsed.scale in SCALE_PRESETS ? parsed.scale : DEFAULT_THEME.scale
				};
			}
		} catch {}
		applyToDom(this.config);
	}

	update(partial: Partial<ThemeConfig>) {
		this.config = { ...this.config, ...partial };
		applyToDom(this.config);
		try {
			localStorage.setItem(STORAGE_KEY, JSON.stringify(this.config));
		} catch {}
	}

	reset() {
		this.update({ ...DEFAULT_THEME });
	}
}

export const theme = new ThemeStore();
