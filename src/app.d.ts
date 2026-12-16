import type { RolePermissions } from '$lib/permissions.js';

// See https://svelte.dev/docs/kit/types#app.d.ts
// for information about these interfaces
declare global {
	namespace App {
		// interface Error {}
		interface Locals {
			user: {
				id: number;
				username: string;
				role: string;
				is_owner?: number;
				custom_role_id?: number | null;
				custom_role_name?: string | null;
				created_at?: string;
			} | null;
			authDisabled: boolean;
			permissions: RolePermissions;
			realPermissions?: RolePermissions;
			previewRole?: {
				id: number;
				name: string;
				system_key: 'admin' | 'user' | null;
			} | null;
		}
		// interface PageData {}
		// interface PageState {}
		// interface Platform {}
	}
}

export {};
