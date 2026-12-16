export type PermissionKey =
	| 'view_vault'
	| 'manage_fixer'
	| 'manage_lrc'
	| 'manage_scan'
	| 'manage_tagger'
	| 'manage_uploads'
	| 'manage_requests'
	| 'manage_users'
	| 'manage_system';

export type RolePermissions = Record<PermissionKey, boolean>;

export interface CustomRole {
	id: number;
	name: string;
	description: string;
	permissions: RolePermissions;
	system_key?: 'admin' | 'user' | null;
	created_at?: string;
	updated_at?: string;
}

export const PERMISSION_DEFS: Array<{
	key: PermissionKey;
	label: string;
	description: string;
}> = [
	{
		key: 'view_vault',
		label: 'Vault & Albums',
		description: 'Browse Vault, edit albums/tracks, and use Add Album'
	},
	{
		key: 'manage_fixer',
		label: 'Track Fixer',
		description: 'Access Fixer tab, edit quality ratings, and configure Fixer Rules'
	},
	{
		key: 'manage_lrc',
		label: 'LRC Maker Studio',
		description: 'Create, sync, and edit companion .lrc lyrics on disk'
	},
	{
		key: 'manage_scan',
		label: 'Library Scanner',
		description: 'Scan server music folders, import/unvault albums, enrich artists'
	},
	{
		key: 'manage_tagger',
		label: 'MusicBrainz Tagger',
		description: 'Tag audio files, rename tracks, and download cover art'
	},
	{
		key: 'manage_uploads',
		label: 'Uploads & yt-dlp',
		description: 'Upload audio files, create music folders, and download FLAC via yt-dlp'
	},
	{
		key: 'manage_requests',
		label: 'Manage Requests',
		description: 'Approve, complete, reject, or delete anyone’s music requests'
	},
	{
		key: 'manage_users',
		label: 'Users & Roles',
		description: 'Create/edit non-owner users and manage custom roles'
	},
	{
		key: 'manage_system',
		label: 'System Settings',
		description: 'Access System tab (toggle Requests tab, view server info)'
	}
];

export const ALL_PERMISSIONS: RolePermissions = {
	view_vault: true,
	manage_fixer: true,
	manage_lrc: true,
	manage_scan: true,
	manage_tagger: true,
	manage_uploads: true,
	manage_requests: true,
	manage_users: true,
	manage_system: true
};

export const EMPTY_PERMISSIONS: RolePermissions = {
	view_vault: false,
	manage_fixer: false,
	manage_lrc: false,
	manage_scan: false,
	manage_tagger: false,
	manage_uploads: false,
	manage_requests: false,
	manage_users: false,
	manage_system: false
};

export function parsePermissions(raw: unknown): RolePermissions {
	const result: RolePermissions = { ...EMPTY_PERMISSIONS };
	if (!raw) return result;
	let obj: any = raw;
	if (typeof raw === 'string') {
		try {
			obj = JSON.parse(raw);
		} catch {
			return result;
		}
	}
	if (obj && typeof obj === 'object') {
		for (const def of PERMISSION_DEFS) {
			result[def.key] = Boolean(obj[def.key]);
		}
	}
	return result;
}
