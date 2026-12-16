<script lang="ts">
	import { onMount } from 'svelte';
	import type { PageData, ActionData } from './$types.js';
	import {
		Settings,
		User,
		KeyRound,
		Lock,
		Eye,
		EyeOff,
		Shield,
		ShieldCheck,
		AlertTriangle,
		CheckCircle2,
		AlertCircle,
		HardDrive,
		Folder,
		Layers,
		Radio,
		Smartphone,
		Copy,
		Check,
		Users,
		UserPlus,
		Trash2,
		Heart,
		Music,
		X,
		ShieldAlert,
		ChevronDown,
		ChevronLeft,
		Wrench,
		Zap,
		Download,
		ArrowDownCircle,
		RefreshCw,
		Palette,
		RotateCcw,
		Crown,
		Pencil,
		Plus
	} from '@lucide/svelte';
	import {
		PERMISSION_DEFS,
		EMPTY_PERMISSIONS,
		type CustomRole,
		type RolePermissions
	} from '$lib/permissions.js';
	import { confirmAction, alertAction } from '$lib/services/dialog.svelte.js';
	import { offlineStorage } from '$lib/services/offline.svelte.js';
	import {
		theme,
		THEME_PRESETS,
		ACCENT_PRESETS,
		SURFACE_PRESETS,
		RADIUS_PRESETS,
		BLUR_PRESETS,
		SCALE_PRESETS,
		type AccentPreset,
		type SurfacePreset,
		type RadiusPreset,
		type BlurPreset,
		type ScalePreset
	} from '$lib/services/theme.svelte.js';
	import CustomSelect from '$lib/components/CustomSelect.svelte';
	import { invalidateAll } from '$app/navigation';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	// Active Tab State (Default: 'users' if allowed to manage users, otherwise 'account')
	let activeTab = $state<'users' | 'account' | 'appearance' | 'subsonic' | 'system'>(
		data.permissions?.manage_users ? 'users' : 'account'
	);

	// Music Requests feature toggle state
	let requestsEnabled = $state<boolean>(data.requestsEnabled ?? true);
	let togglingRequests = $state(false);
	$effect(() => {
		requestsEnabled = data.requestsEnabled ?? true;
	});

	async function toggleRequestsFeature(nextVal: boolean) {
		if (togglingRequests || data.requestsDisabledByEnv) return;
		togglingRequests = true;
		try {
			const res = await fetch('/api/settings/requests', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ enabled: nextVal })
			});
			const resData = await res.json();
			if (res.ok) {
				requestsEnabled = Boolean(resData.enabled);
				await invalidateAll();
			} else {
				await alertAction(resData.error || 'Failed to update Requests setting', 'Error');
			}
		} finally {
			togglingRequests = false;
		}
	}

	// Account Password Change State
	let currentPassword = $state('');
	let newPassword = $state('');
	let confirmPassword = $state('');

	let showCurrent = $state(false);
	let showNew = $state(false);
	let showConfirm = $state(false);

	let isSubmitting = $state(false);
	let clientError = $state<string | null>(null);
	let clientSuccess = $state<string | null>(null);

	// Mobile UI Preferences
	let showMobileNavbarSetting = $state(false);
	let showMobileFullFeaturesSetting = $state(false);
	let isNativeAndroidApp = $state(false);
	let androidAppVersion = $state<string | null>(null);
	let isReloading = $state(false);

	function handleBackToPlayer() {
		if (typeof (window as any).TraxNative?.navigateToPlayer === 'function') {
			(window as any).TraxNative.navigateToPlayer();
			return;
		}
		if (window.history.length > 1 && document.referrer.includes('/player')) {
			window.history.back();
		} else {
			window.location.href = '/player';
		}
	}

	async function forceReloadApp() {
		if (isReloading) return;
		isReloading = true;
		try {
			// 1. Unregister any service workers to purge cached bundles
			if (typeof navigator !== 'undefined' && 'serviceWorker' in navigator) {
				const registrations = await navigator.serviceWorker.getRegistrations();
				for (const registration of registrations) {
					await registration.unregister();
				}
			}

			// 2. Clear all cache storages (preserving offline IndexedDB audio)
			if (typeof caches !== 'undefined') {
				const keys = await caches.keys();
				for (const key of keys) {
					await caches.delete(key);
				}
			}

			// 3. Clear session storage
			try {
				sessionStorage.clear();
			} catch {}

			// 4. Native Android App: invoke native cache wipe and reload
			if (typeof (window as any).TraxNative?.reloadApp === 'function') {
				(window as any).TraxNative.reloadApp(true);
				return;
			}

			// 5. Browser / PWA hard reload
			const url = new URL(window.location.href);
			url.searchParams.set('_tv_reload', Date.now().toString());
			window.location.replace(url.toString());
		} catch {
			window.location.reload();
		}
	}

	onMount(() => {
		if (typeof window !== 'undefined') {
			if ((window as any).TraxNative || navigator.userAgent.includes('TraxVaultAndroid')) {
				isNativeAndroidApp = true;
				try {
					androidAppVersion = (window as any).TraxNative?.getVersion() || '1.7.62';
				} catch {
					androidAppVersion = '1.7.62';
				}
			}
		}

		try {
			showMobileNavbarSetting = localStorage.getItem('traxvault_show_mobile_navbar') === 'true';
			showMobileFullFeaturesSetting = localStorage.getItem('traxvault_mobile_full_features') === 'true';
		} catch {}

		offlineStorage.refreshStats().catch(() => {});

		const update = () => {
			try {
				showMobileNavbarSetting = localStorage.getItem('traxvault_show_mobile_navbar') === 'true';
				showMobileFullFeaturesSetting = localStorage.getItem('traxvault_mobile_full_features') === 'true';
			} catch {}
		};

		window.addEventListener('storage', update);
		window.addEventListener('traxvault:navbar-toggle', update);
		window.addEventListener('traxvault:mobile-features-toggle', update);

		return () => {
			window.removeEventListener('storage', update);
			window.removeEventListener('traxvault:navbar-toggle', update);
			window.removeEventListener('traxvault:mobile-features-toggle', update);
		};
	});

	function handleToggleMobileNavbar(val: boolean) {
		showMobileNavbarSetting = val;
		try {
			localStorage.setItem('traxvault_show_mobile_navbar', val ? 'true' : 'false');
			window.dispatchEvent(new Event('traxvault:navbar-toggle'));
		} catch {}
	}

	function handleToggleMobileFullFeatures(val: boolean) {
		showMobileFullFeaturesSetting = val;
		try {
			localStorage.setItem('traxvault_mobile_full_features', val ? 'true' : 'false');
			window.dispatchEvent(new Event('traxvault:mobile-features-toggle'));
		} catch {}
	}

	function formatBytes(bytes: number): string {
		if (!bytes || bytes <= 0) return '0 B';
		const k = 1024;
		const sizes = ['B', 'KB', 'MB', 'GB', 'TB'];
		const i = Math.floor(Math.log(bytes) / Math.log(k));
		return `${parseFloat((bytes / Math.pow(k, i)).toFixed(1))} ${sizes[i]}`;
	}

	// Subsonic State
	let copiedServerUrl = $state(false);
	let showSubsonicCacheTips = $state(false);

	function copyServerUrl() {
		navigator.clipboard.writeText(data.serverBaseUrl);
		copiedServerUrl = true;
		setTimeout(() => {
			copiedServerUrl = false;
		}, 2000);
	}

	// Multi-User & Custom Roles Management State
	let usersList = $state<any[]>(data.users || []);
	let rolesList = $state<CustomRole[]>(data.customRoles || []);
	$effect(() => {
		if (data.users) {
			usersList = [...data.users];
		}
	});
	$effect(() => {
		if (data.customRoles) {
			rolesList = [...data.customRoles];
		}
	});

	let showAddUserModal = $state(false);
	let newUsername = $state('');
	let newUserPassword = $state('');
	let newUserRoleSelection = $state<string>('user');
	let isAddingUser = $state(false);
	let addUserError = $state<string | null>(null);

	// Custom Role Modal State
	let showRoleModal = $state(false);
	let editingRoleId = $state<number | null>(null);
	let editingRoleSystemKey = $state<'admin' | 'user' | null>(null);
	let roleName = $state('');
	let roleDesc = $state('');
	let rolePerms = $state<RolePermissions>({ ...EMPTY_PERMISSIONS });
	let isSavingRole = $state(false);
	let roleModalError = $state<string | null>(null);
	let enteringRoleId = $state<number | null>(null);

	async function handleEnterRole(role: CustomRole) {
		if (enteringRoleId !== null) return;
		enteringRoleId = role.id;
		try {
			const res = await fetch('/api/admin/roles/preview', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ roleId: role.id })
			});
			const json = await res.json();
			if (!res.ok) {
				await alertAction(json.error || 'Failed to enter role preview', 'Error');
				enteringRoleId = null;
				return;
			}
			window.location.href = role.permissions.view_vault ? '/' : '/player';
		} catch (err: any) {
			await alertAction(err.message || 'Network error', 'Error');
			enteringRoleId = null;
		}
	}

	const assignableRoleOptions = $derived.by(() => {
		const opts: Array<{ value: string; label: string }> = [
			{ value: 'user', label: 'User' }
		];
		for (const r of rolesList) {
			if (r.system_key) continue;
			opts.push({ value: `custom:${r.id}`, label: r.name });
		}
		if (data.isOwner) {
			opts.push({ value: 'admin', label: 'Admin' });
		}
		return opts;
	});

	function getUserRoleSelection(u: any): string {
		if (u.role === 'admin') return 'admin';
		if (u.custom_role_id) return `custom:${u.custom_role_id}`;
		return 'user';
	}

	function parseRoleSelection(sel: string): { role: 'user' | 'admin'; customRoleId: number | null } {
		if (sel === 'admin') return { role: 'admin', customRoleId: null };
		if (sel.startsWith('custom:')) {
			const id = Number(sel.slice(7));
			return { role: 'user', customRoleId: Number.isFinite(id) ? id : null };
		}
		return { role: 'user', customRoleId: null };
	}

	async function fetchRoles() {
		try {
			const res = await fetch('/api/admin/roles');
			if (res.ok) {
				const json = await res.json();
				rolesList = json.roles || [];
			}
		} catch (err) {
			console.error('Failed to refresh roles:', err);
		}
	}

	function openCreateRoleModal() {
		editingRoleId = null;
		editingRoleSystemKey = null;
		roleName = '';
		roleDesc = '';
		rolePerms = { ...EMPTY_PERMISSIONS };
		roleModalError = null;
		showRoleModal = true;
	}

	function openEditRoleModal(role: CustomRole) {
		editingRoleId = role.id;
		editingRoleSystemKey = role.system_key ?? null;
		roleName = role.name;
		roleDesc = role.description || '';
		rolePerms = { ...EMPTY_PERMISSIONS, ...role.permissions };
		roleModalError = null;
		showRoleModal = true;
	}

	async function handleSaveRole(e: SubmitEvent) {
		e.preventDefault();
		roleModalError = null;
		if (!roleName.trim() || roleName.trim().length < 2) {
			roleModalError = 'Role name must be at least 2 characters';
			return;
		}
		isSavingRole = true;
		try {
			const url = editingRoleId ? `/api/admin/roles/${editingRoleId}` : '/api/admin/roles';
			const method = editingRoleId ? 'PATCH' : 'POST';
			const res = await fetch(url, {
				method,
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					name: roleName.trim(),
					description: roleDesc.trim(),
					permissions: rolePerms
				})
			});
			const json = await res.json();
			if (!res.ok) {
				roleModalError = json.error || 'Failed to save role';
				return;
			}
			showRoleModal = false;
			await Promise.all([fetchRoles(), fetchUsers()]);
		} catch (err: any) {
			roleModalError = err.message || 'Network error occurred';
		} finally {
			isSavingRole = false;
		}
	}

	async function handleDeleteRole(role: CustomRole) {
		const confirmed = await confirmAction({
			title: 'Delete Custom Role',
			message: `Delete role "${role.name}"? Any users assigned to this role will revert to standard User access.`,
			confirmText: 'Delete Role',
			danger: true
		});
		if (!confirmed) return;

		try {
			const res = await fetch(`/api/admin/roles/${role.id}`, { method: 'DELETE' });
			const json = await res.json();
			if (!res.ok) {
				await alertAction(json.error || 'Failed to delete role', 'Error');
				return;
			}
			await Promise.all([fetchRoles(), fetchUsers()]);
		} catch (err: any) {
			await alertAction(err.message || 'Network error', 'Error');
		}
	}

	let showResetPwModal = $state(false);
	let resetTargetUser = $state<{ id: number; username: string } | null>(null);
	let adminResetNewPw = $state('');
	let adminResetConfirmPw = $state('');
	let isResettingPw = $state(false);
	let resetPwError = $state<string | null>(null);
	let resetPwSuccess = $state<string | null>(null);

	async function fetchUsers() {
		try {
			const res = await fetch('/api/admin/users');
			if (res.ok) {
				const json = await res.json();
				usersList = json.users || [];
			}
		} catch (err) {
			console.error('Failed to refresh users:', err);
		}
	}

	async function handleAddUser(e: SubmitEvent) {
		e.preventDefault();
		addUserError = null;
		if (!newUsername || newUsername.trim().length < 3) {
			addUserError = 'Username must be at least 3 characters';
			return;
		}
		if (!newUserPassword || newUserPassword.length < 6) {
			addUserError = 'Password must be at least 6 characters';
			return;
		}
		isAddingUser = true;
		try {
			const parsed = parseRoleSelection(newUserRoleSelection);
			const res = await fetch('/api/admin/users', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					username: newUsername.trim(),
					password: newUserPassword,
					role: parsed.role,
					customRoleId: parsed.customRoleId
				})
			});
			const json = await res.json();
			if (!res.ok) {
				addUserError = json.error || 'Failed to create user account';
				return;
			}
			newUsername = '';
			newUserPassword = '';
			newUserRoleSelection = 'user';
			showAddUserModal = false;
			await fetchUsers();
		} catch (err: any) {
			addUserError = err.message || 'Network error occurred';
		} finally {
			isAddingUser = false;
		}
	}

	async function handleAssignUserRole(targetUser: any, nextSelection: string) {
		const currentSelection = getUserRoleSelection(targetUser);
		if (nextSelection === currentSelection) return;

		const parsed = parseRoleSelection(nextSelection);
		const label = assignableRoleOptions.find((o) => o.value === nextSelection)?.label || nextSelection;
		const confirmed = await confirmAction({
			title: 'Change User Role',
			message: `Assign "${targetUser.username}" to ${label}?`,
			confirmText: 'Update Role'
		});
		if (!confirmed) return;

		try {
			const res = await fetch(`/api/admin/users/${targetUser.id}`, {
				method: 'PATCH',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					role: parsed.role,
					customRoleId: parsed.customRoleId
				})
			});
			const json = await res.json();
			if (!res.ok) {
				await alertAction(json.error || 'Failed to update role', 'Error');
				return;
			}
			await fetchUsers();
		} catch (err: any) {
			await alertAction(err.message || 'Network error', 'Error');
		}
	}

	function openResetPasswordModal(targetUser: any) {
		resetTargetUser = { id: targetUser.id, username: targetUser.username };
		adminResetNewPw = '';
		adminResetConfirmPw = '';
		resetPwError = null;
		resetPwSuccess = null;
		showResetPwModal = true;
	}

	async function handleAdminResetPassword(e: SubmitEvent) {
		e.preventDefault();
		if (!resetTargetUser) return;
		resetPwError = null;
		resetPwSuccess = null;

		if (!adminResetNewPw || adminResetNewPw.length < 6) {
			resetPwError = 'Password must be at least 6 characters';
			return;
		}
		if (adminResetNewPw !== adminResetConfirmPw) {
			resetPwError = 'Passwords do not match';
			return;
		}

		isResettingPw = true;
		try {
			const res = await fetch(`/api/admin/users/${resetTargetUser.id}`, {
				method: 'PATCH',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ newPassword: adminResetNewPw })
			});
			const json = await res.json();
			if (!res.ok) {
				resetPwError = json.error || 'Failed to reset password';
				return;
			}
			resetPwSuccess = `Password for ${resetTargetUser.username} successfully updated!`;
			setTimeout(() => {
				showResetPwModal = false;
			}, 1200);
		} catch (err: any) {
			resetPwError = err.message || 'Network error occurred';
		} finally {
			isResettingPw = false;
		}
	}

	async function handleDeleteUser(targetUser: any) {
		const confirmed = await confirmAction({
			title: 'Delete User Account',
			message: `Are you sure you want to delete user "${targetUser.username}"? This action cannot be undone and will delete all their playlists and saved data.`,
			confirmText: 'Delete User',
			danger: true
		});
		if (!confirmed) return;

		try {
			const res = await fetch(`/api/admin/users/${targetUser.id}`, {
				method: 'DELETE'
			});
			const json = await res.json();
			if (!res.ok) {
				await alertAction(json.error || 'Failed to delete user', 'Error');
				return;
			}
			await fetchUsers();
		} catch (err: any) {
			await alertAction(err.message || 'Network error', 'Error');
		}
	}

	const passwordsMatch = $derived(
		newPassword.length > 0 && confirmPassword.length > 0 && newPassword === confirmPassword
	);

	async function handleSubmit(e: SubmitEvent) {
		e.preventDefault();
		clientError = null;
		clientSuccess = null;

		if (!currentPassword) {
			clientError = 'Please enter your current password';
			return;
		}

		if (!newPassword || newPassword.length < 6) {
			clientError = 'New password must be at least 6 characters long';
			return;
		}

		if (newPassword !== confirmPassword) {
			clientError = 'New passwords do not match';
			return;
		}

		isSubmitting = true;

		try {
			const res = await fetch('/api/auth/change-password', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					currentPassword,
					newPassword,
					confirmPassword
				})
			});

			const result = await res.json();

			if (!res.ok) {
				clientError = result.error || 'Failed to update password';
				isSubmitting = false;
				return;
			}

			clientSuccess = 'Password updated successfully!';
			currentPassword = '';
			newPassword = '';
			confirmPassword = '';
		} catch (err: any) {
			console.error('Password change error:', err);
			clientError = 'A network error occurred. Please try again.';
		} finally {
			isSubmitting = false;
		}
	}
</script>

<svelte:head>
	<title>Trax Vault - Settings</title>
</svelte:head>

<div class="mx-auto max-w-6xl px-4 py-8 sm:px-6">
	<!-- Top Navigation & Utility Actions -->
	<div class="flex items-center justify-between gap-3 mb-5">
		<button
			type="button"
			onclick={handleBackToPlayer}
			class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-neutral-900 border border-neutral-800 text-xs font-semibold text-emerald-400 hover:text-emerald-300 hover:border-emerald-700/60 active:scale-95 transition shadow-sm cursor-pointer"
		>
			<ChevronLeft class="w-4 h-4" />
			<span>Back to Player</span>
		</button>

		<button
			type="button"
			onclick={forceReloadApp}
			disabled={isReloading}
			class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-neutral-900 border border-neutral-800 text-xs font-semibold text-neutral-300 hover:text-white hover:border-neutral-700 active:scale-95 transition shadow-sm cursor-pointer disabled:opacity-50"
			title="Force reload latest version and purge cached bundles"
		>
			<RefreshCw class="w-3.5 h-3.5 {isReloading ? 'animate-spin text-emerald-400' : 'text-neutral-400'}" />
			<span>{isReloading ? 'Reloading...' : 'Force Reload App'}</span>
		</button>
	</div>

	<!-- Page Header -->
	<div class="mb-6 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
		<div class="flex items-center gap-3">
			<div class="flex h-11 w-11 items-center justify-center rounded-lg bg-emerald-950/80 border border-emerald-600/40 text-emerald-400 shadow-lg shadow-emerald-950/50">
				<Settings class="h-6 w-6" />
			</div>
			<div>
				<h1 class="text-2xl font-black text-white sm:text-3xl">Settings</h1>
				<p class="text-xs text-neutral-400">
					Manage user accounts, credentials, Subsonic streaming, and server configuration
				</p>
			</div>
		</div>
	</div>

	<!-- Auth Disabled Warning Banner -->
	{#if data.authDisabled}
		<div class="mb-6 rounded-lg border border-amber-600/40 bg-amber-950/40 p-4 sm:p-5 text-amber-200 shadow-xl backdrop-blur-md">
			<div class="flex items-start gap-3.5">
				<AlertTriangle class="h-5 w-5 shrink-0 text-amber-400 mt-0.5" />
				<div class="text-xs leading-relaxed space-y-1">
					<p class="font-bold text-amber-300">
						Authentication Bypassed (AUTH_DISABLED=true)
					</p>
					<p class="text-amber-200/80">
						Standard session authentication is currently turned off via environment configuration. Every request operates under the synthetic administrator profile. Password modifications are disabled in this mode.
					</p>
				</div>
			</div>
		</div>
	{/if}

	<!-- Master-Detail Navigation: Sidebar List on Left, Active Settings on Right -->
	<div class="flex flex-col md:flex-row gap-6 items-start">
		<!-- Left Navigation Menu (Desktop Vertical List & Mobile Horizontal Pills) -->
		<div class="w-full md:w-64 lg:w-72 shrink-0">
			<!-- Mobile Horizontal Switcher -->
			<div class="flex items-center gap-1.5 overflow-x-auto pb-2 md:hidden">
				{#if data.permissions?.manage_users}
					<button
						type="button"
						onclick={() => (activeTab = 'users')}
						class="flex items-center gap-2 px-3.5 py-2 rounded-md text-xs font-semibold shrink-0 transition cursor-pointer {activeTab === 'users'
							? 'bg-emerald-500 text-neutral-950 shadow-md'
							: 'bg-neutral-900 border border-neutral-800 text-neutral-300'}"
					>
						<Users class="w-4 h-4" />
						<span>Users ({usersList.length})</span>
					</button>
				{/if}
				<button
					type="button"
					onclick={() => (activeTab = 'account')}
					class="flex items-center gap-2 px-3.5 py-2 rounded-md text-xs font-semibold shrink-0 transition cursor-pointer {activeTab === 'account'
						? 'bg-emerald-500 text-neutral-950 shadow-md'
						: 'bg-neutral-900 border border-neutral-800 text-neutral-300'}"
				>
					<User class="w-4 h-4" />
					<span>Account</span>
				</button>
				<button
					type="button"
					onclick={() => (activeTab = 'appearance')}
					class="flex items-center gap-2 px-3.5 py-2 rounded-md text-xs font-semibold shrink-0 transition cursor-pointer {activeTab === 'appearance'
						? 'bg-emerald-500 text-neutral-950 shadow-md'
						: 'bg-neutral-900 border border-neutral-800 text-neutral-300'}"
				>
					<Palette class="w-4 h-4" />
					<span>Appearance</span>
				</button>
				<button
					type="button"
					onclick={() => (activeTab = 'subsonic')}
					class="flex items-center gap-2 px-3.5 py-2 rounded-md text-xs font-semibold shrink-0 transition cursor-pointer {activeTab === 'subsonic'
						? 'bg-emerald-500 text-neutral-950 shadow-md'
						: 'bg-neutral-900 border border-neutral-800 text-neutral-300'}"
				>
					<Radio class="w-4 h-4" />
					<span>Subsonic</span>
				</button>
				{#if data.permissions?.manage_system}
					<button
						type="button"
						onclick={() => (activeTab = 'system')}
						class="flex items-center gap-2 px-3.5 py-2 rounded-md text-xs font-semibold shrink-0 transition cursor-pointer {activeTab === 'system'
							? 'bg-emerald-500 text-neutral-950 shadow-md'
							: 'bg-neutral-900 border border-neutral-800 text-neutral-300'}"
					>
						<HardDrive class="w-4 h-4" />
						<span>System</span>
					</button>
				{/if}
			</div>

			<!-- Desktop Vertical List -->
			<div class="hidden md:flex flex-col gap-1.5 p-2 rounded-lg border border-neutral-800 bg-neutral-900/60 backdrop-blur-xl">
				{#if data.permissions?.manage_users}
					<button
						type="button"
						onclick={() => (activeTab = 'users')}
						class="w-full flex items-center justify-between p-3 rounded-md text-left text-xs transition cursor-pointer {activeTab === 'users'
							? 'bg-emerald-950/80 border border-emerald-500/40 text-emerald-300 font-bold shadow-md'
							: 'text-neutral-400 hover:text-white hover:bg-neutral-800/60 border border-transparent font-medium'}"
					>
						<div class="flex items-center gap-3">
							<div class="w-7 h-7 rounded-lg flex items-center justify-center {activeTab === 'users' ? 'bg-emerald-500 text-neutral-950' : 'bg-neutral-800 text-neutral-400'}">
								<Users class="w-4 h-4" />
							</div>
							<div>
								<div class="text-xs font-semibold {activeTab === 'users' ? 'text-white' : 'text-neutral-200'}">Users &amp; Roles</div>
								<div class="text-[10px] text-neutral-500">Accounts &amp; permissions</div>
							</div>
						</div>
						<span class="text-[10px] font-bold px-2 py-0.5 rounded-full {activeTab === 'users' ? 'bg-emerald-500/30 text-emerald-300 border border-emerald-500/50' : 'bg-neutral-800 text-neutral-400'}">
							{usersList.length}
						</span>
					</button>
				{/if}

				<button
					type="button"
					onclick={() => (activeTab = 'account')}
					class="w-full flex items-center justify-between p-3 rounded-md text-left text-xs transition cursor-pointer {activeTab === 'account'
						? 'bg-emerald-950/80 border border-emerald-500/40 text-emerald-300 font-bold shadow-md'
						: 'text-neutral-400 hover:text-white hover:bg-neutral-800/60 border border-transparent font-medium'}"
				>
					<div class="flex items-center gap-3">
						<div class="w-7 h-7 rounded-lg flex items-center justify-center {activeTab === 'account' ? 'bg-emerald-500 text-neutral-950' : 'bg-neutral-800 text-neutral-400'}">
							<User class="w-4 h-4" />
						</div>
						<div>
							<div class="text-xs font-semibold {activeTab === 'account' ? 'text-white' : 'text-neutral-200'}">Account</div>
							<div class="text-[10px] text-neutral-500">Profile & password</div>
						</div>
					</div>
				</button>

				<button
					type="button"
					onclick={() => (activeTab = 'appearance')}
					class="w-full flex items-center justify-between p-3 rounded-md text-left text-xs transition cursor-pointer {activeTab === 'appearance'
						? 'bg-emerald-950/80 border border-emerald-500/40 text-emerald-300 font-bold shadow-md'
						: 'text-neutral-400 hover:text-white hover:bg-neutral-800/60 border border-transparent font-medium'}"
				>
					<div class="flex items-center gap-3">
						<div class="w-7 h-7 rounded-lg flex items-center justify-center {activeTab === 'appearance' ? 'bg-emerald-500 text-neutral-950' : 'bg-neutral-800 text-neutral-400'}">
							<Palette class="w-4 h-4" />
						</div>
						<div>
							<div class="text-xs font-semibold {activeTab === 'appearance' ? 'text-white' : 'text-neutral-200'}">Appearance</div>
							<div class="text-[10px] text-neutral-500">Theme, colors & radius</div>
						</div>
					</div>
				</button>

				<button
					type="button"
					onclick={() => (activeTab = 'subsonic')}
					class="w-full flex items-center justify-between p-3 rounded-md text-left text-xs transition cursor-pointer {activeTab === 'subsonic'
						? 'bg-emerald-950/80 border border-emerald-500/40 text-emerald-300 font-bold shadow-md'
						: 'text-neutral-400 hover:text-white hover:bg-neutral-800/60 border border-transparent font-medium'}"
				>
					<div class="flex items-center gap-3">
						<div class="w-7 h-7 rounded-lg flex items-center justify-center {activeTab === 'subsonic' ? 'bg-emerald-500 text-neutral-950' : 'bg-neutral-800 text-neutral-400'}">
							<Radio class="w-4 h-4" />
						</div>
						<div>
							<div class="text-xs font-semibold {activeTab === 'subsonic' ? 'text-white' : 'text-neutral-200'}">Subsonic API</div>
							<div class="text-[10px] text-neutral-500">Mobile & desktop apps</div>
						</div>
					</div>
				</button>

				{#if data.permissions?.manage_system}
					<button
						type="button"
						onclick={() => (activeTab = 'system')}
						class="w-full flex items-center justify-between p-3 rounded-md text-left text-xs transition cursor-pointer {activeTab === 'system'
							? 'bg-emerald-950/80 border border-emerald-500/40 text-emerald-300 font-bold shadow-md'
							: 'text-neutral-400 hover:text-white hover:bg-neutral-800/60 border border-transparent font-medium'}"
					>
						<div class="flex items-center gap-3">
							<div class="w-7 h-7 rounded-lg flex items-center justify-center {activeTab === 'system' ? 'bg-emerald-500 text-neutral-950' : 'bg-neutral-800 text-neutral-400'}">
								<HardDrive class="w-4 h-4" />
							</div>
							<div>
								<div class="text-xs font-semibold {activeTab === 'system' ? 'text-white' : 'text-neutral-200'}">System</div>
								<div class="text-[10px] text-neutral-500">Version & storage paths</div>
							</div>
						</div>
					</button>
				{/if}
			</div>
		</div>

		<!-- Right Detail View: Full Settings of Selected Tab -->
		<div class="flex-1 min-w-0 w-full space-y-6">
			<!-- TAB 1: USERS & CUSTOM ROLES -->
			{#if activeTab === 'users' && data.permissions?.manage_users}
				<div class="rounded-lg border border-neutral-800 bg-neutral-900/60 p-6 sm:p-8 backdrop-blur-xl shadow-xl">
					<div class="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4 border-b border-neutral-800/80 pb-5 mb-6">
						<div class="flex items-center gap-3">
							<div class="flex h-10 w-10 items-center justify-center rounded-md bg-purple-950/80 border border-purple-600/40 text-purple-400">
								<Users class="h-5 w-5" />
							</div>
							<div>
								<div class="flex items-center gap-2">
									<h2 class="text-base font-bold text-white">User Accounts</h2>
									<span class="rounded-full bg-neutral-800 px-2 py-0.5 text-[10px] font-semibold text-neutral-400">
										{usersList.length} total
									</span>
								</div>
								<p class="text-xs text-neutral-400">Manage user logins, custom roles, and Subsonic streaming privileges</p>
							</div>
						</div>

						<div class="flex flex-wrap items-center gap-2">
							{#if data.registrationDisabled}
								<span
									class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-[11px] font-medium bg-amber-950/60 border border-amber-600/40 text-amber-300"
									title="DISABLE_REGISTRATION=true: Users cannot register on their own"
								>
									<ShieldAlert class="h-3 w-3" /> Registration Disabled
								</span>
							{:else}
								<span
									class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-[11px] font-medium bg-emerald-950/60 border border-emerald-600/40 text-emerald-300"
									title="Public registration is enabled via /register"
								>
									<CheckCircle2 class="h-3 w-3" /> Public Registration Active
								</span>
							{/if}

							<button
								type="button"
								onclick={() => { showAddUserModal = true; addUserError = null; newUserRoleSelection = 'user'; }}
								class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold shadow-md shadow-emerald-950 transition cursor-pointer"
							>
								<UserPlus class="h-3.5 w-3.5" />
								<span>Add User</span>
							</button>
						</div>
					</div>

					<!-- Users List -->
					<div class="space-y-3">
						{#each usersList as u (u.id)}
							{@const isTargetOwner = u.is_owner === 1}
							{@const canModifyTarget = u.id !== data.account?.id && !isTargetOwner && (u.role !== 'admin' || data.isOwner)}
							<div class="flex flex-col sm:flex-row sm:items-center sm:justify-between p-3.5 sm:p-4 rounded-lg border border-neutral-800/80 bg-neutral-950/50 hover:bg-neutral-950/80 transition gap-3">
								<div class="flex items-center gap-3">
									<div class="flex h-9 w-9 shrink-0 items-center justify-center rounded-md font-bold text-xs uppercase {isTargetOwner ? 'bg-amber-950/80 text-amber-300 border border-amber-500/50' : u.role === 'admin' ? 'bg-emerald-950 text-emerald-300 border border-emerald-600/40' : u.custom_role_name ? 'bg-emerald-950/60 text-emerald-300 border border-emerald-700/40' : 'bg-neutral-800 text-neutral-300 border border-neutral-700'}">
										{u.username.slice(0, 2)}
									</div>
									<div>
										<div class="flex flex-wrap items-center gap-1.5">
											<span class="text-sm font-semibold text-neutral-100">{u.username}</span>
											{#if isTargetOwner}
												<span class="inline-flex items-center gap-1 px-2 py-0.5 rounded text-[10px] font-bold uppercase tracking-wider bg-amber-950/80 text-amber-300 border border-amber-500/50">
													<Crown class="h-3 w-3" />
													Owner
												</span>
											{:else if u.role === 'admin'}
												<span class="px-2 py-0.5 rounded text-[10px] font-bold uppercase tracking-wider bg-emerald-950/80 text-emerald-300 border border-emerald-600/40">
													Admin
												</span>
											{:else if u.custom_role_name}
												<span class="px-2 py-0.5 rounded text-[10px] font-bold tracking-wider bg-emerald-950/60 text-emerald-300 border border-emerald-700/40">
													{u.custom_role_name}
												</span>
											{:else}
												<span class="px-2 py-0.5 rounded text-[10px] font-bold uppercase tracking-wider bg-neutral-800 text-neutral-400 border border-neutral-700">
													User
												</span>
											{/if}
											{#if u.id === data.account?.id}
												<span class="px-1.5 py-0.5 rounded text-[9px] font-semibold bg-neutral-800 text-neutral-400">
													You
												</span>
											{/if}
										</div>
										<div class="flex items-center gap-3 mt-0.5 text-[11px] text-neutral-500">
											<span class="flex items-center gap-1">
												<Music class="h-3 w-3" />
												{u.playlist_count || 0} playlists
											</span>
											<span>•</span>
											<span class="flex items-center gap-1">
												<Heart class="h-3 w-3" />
												{u.starred_count || 0} starred
											</span>
											{#if u.created_at}
												<span class="hidden sm:inline">•</span>
												<span class="hidden sm:inline">Joined {new Date(u.created_at).toLocaleDateString()}</span>
											{/if}
										</div>
									</div>
								</div>

								<!-- User Actions -->
								<div class="flex items-center gap-2 self-end sm:self-auto pt-2 sm:pt-0 border-t sm:border-t-0 border-neutral-800/60 w-full sm:w-auto justify-end">
									{#if canModifyTarget}
										<div class="w-44">
											<CustomSelect
												value={getUserRoleSelection(u)}
												onchange={(val) => handleAssignUserRole(u, String(val))}
												options={assignableRoleOptions}
											/>
										</div>
										<button
											type="button"
											onclick={() => openResetPasswordModal(u)}
											class="p-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 text-neutral-300 hover:text-white transition cursor-pointer"
											title="Reset Password"
										>
											<KeyRound class="h-3.5 w-3.5" />
										</button>
										<button
											type="button"
											onclick={() => handleDeleteUser(u)}
											class="p-1.5 rounded-lg bg-rose-950/40 hover:bg-rose-900 border border-rose-800/50 text-rose-300 hover:text-white transition cursor-pointer"
											title="Delete User"
										>
											<Trash2 class="h-3.5 w-3.5" />
										</button>
									{:else if isTargetOwner}
										<span class="inline-flex items-center gap-1 text-[11px] text-amber-400/80 font-medium pr-2">
											<Lock class="h-3 w-3" />
											Protected Owner
										</span>
									{:else if u.id === data.account?.id}
										<span class="text-[11px] text-neutral-500 italic pr-2">Current Session</span>
									{:else}
										<span class="inline-flex items-center gap-1 text-[11px] text-neutral-500 italic pr-2">
											<Lock class="h-3 w-3" />
											Owner Only
										</span>
									{/if}
								</div>
							</div>
						{/each}
					</div>
				</div>

				<!-- Roles & Permissions Management Card -->
				<div class="rounded-lg border border-neutral-800 bg-neutral-900/60 p-6 sm:p-8 backdrop-blur-xl shadow-xl">
					<div class="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4 border-b border-neutral-800/80 pb-5 mb-6">
						<div class="flex items-center gap-3">
							<div class="flex h-10 w-10 items-center justify-center rounded-md bg-emerald-950/80 border border-emerald-600/40 text-emerald-400">
								<Shield class="h-5 w-5" />
							</div>
							<div>
								<div class="flex items-center gap-2">
									<h2 class="text-base font-bold text-white">Roles &amp; Permissions</h2>
									<span class="rounded-full bg-neutral-800 px-2 py-0.5 text-[10px] font-semibold text-neutral-400">
										{rolesList.length} total
									</span>
								</div>
								<p class="text-xs text-neutral-400">Inspect or edit default Admin &amp; User permissions, or create custom roles</p>
							</div>
						</div>

						<button
							type="button"
							onclick={openCreateRoleModal}
							class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold shadow-md shadow-emerald-950 transition cursor-pointer shrink-0"
						>
							<Plus class="h-3.5 w-3.5" />
							<span>New Role</span>
						</button>
					</div>

					<div class="space-y-2">
						{#each rolesList as role (role.id)}
							{@const enabledCount = PERMISSION_DEFS.filter((d) => role.permissions[d.key]).length}
							{@const isBuiltIn = Boolean(role.system_key)}
							{@const canEditRole = role.system_key !== 'admin' || data.isOwner}
							{@const canEnterRole = role.system_key !== 'admin' || data.isOwner}
							<div class="px-3.5 py-2.5 rounded-lg border border-neutral-800/80 bg-neutral-950/50 hover:bg-neutral-950/80 transition flex items-center justify-between gap-3">
								<div class="flex items-center gap-2 min-w-0">
									<span class="text-sm font-semibold text-white truncate">{role.name}</span>
									{#if isBuiltIn}
										<span class="text-[10px] font-semibold px-1.5 py-0.5 rounded bg-neutral-800/90 text-neutral-300 border border-neutral-700/80 shrink-0">
											Default
										</span>
									{/if}
									<span class="text-[10px] font-semibold px-2 py-0.5 rounded-full bg-neutral-800 text-neutral-400 shrink-0">
										{enabledCount}/{PERMISSION_DEFS.length}
									</span>
									{#if role.description}
										<span class="hidden sm:inline text-xs text-neutral-500 truncate">— {role.description}</span>
									{/if}
								</div>

								<div class="flex items-center gap-1.5 shrink-0">
									{#if canEnterRole}
										<button
											type="button"
											onclick={() => handleEnterRole(role)}
											disabled={enteringRoleId !== null}
											class="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg bg-amber-950/50 hover:bg-amber-900/60 border border-amber-700/40 text-xs font-medium text-amber-300 hover:text-amber-200 transition cursor-pointer disabled:opacity-50"
											title="Preview Trax Vault as this role"
										>
											<Eye class="h-3.5 w-3.5" />
											<span>{enteringRoleId === role.id ? 'Entering...' : 'Enter'}</span>
										</button>
									{/if}
									{#if canEditRole}
										<button
											type="button"
											onclick={() => openEditRoleModal(role)}
											class="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg bg-neutral-800 hover:bg-neutral-700 text-xs font-medium text-neutral-200 transition cursor-pointer"
										>
											<Pencil class="h-3.5 w-3.5" />
											<span>Edit</span>
										</button>
									{:else}
										<span class="inline-flex items-center gap-1 text-[11px] text-neutral-500 italic px-2 py-1">
											<Lock class="h-3 w-3" />
											Owner Only
										</span>
									{/if}
									{#if !isBuiltIn}
										<button
											type="button"
											onclick={() => handleDeleteRole(role)}
											class="p-1.5 rounded-lg bg-rose-950/40 hover:bg-rose-900 border border-rose-800/50 text-rose-300 hover:text-white transition cursor-pointer"
											title="Delete Role"
										>
											<Trash2 class="h-3.5 w-3.5" />
										</button>
									{/if}
								</div>
							</div>
						{/each}
					</div>
				</div>

			<!-- TAB 2: ACCOUNT & SECURITY -->
			{:else if activeTab === 'account'}
				<div class="space-y-6">
					<!-- Account Profile Card -->
					<div class="rounded-lg border border-neutral-800 bg-neutral-900/60 p-6 sm:p-8 backdrop-blur-xl shadow-xl">
						<div class="flex items-center gap-3 border-b border-neutral-800/80 pb-5 mb-6">
							<div class="flex h-10 w-10 items-center justify-center rounded-md bg-neutral-800 border border-neutral-700 text-emerald-400">
								<User class="h-5 w-5" />
							</div>
							<div>
								<h2 class="text-base font-bold text-white">Account Profile</h2>
								<p class="text-xs text-neutral-400">Current login details & active sessions</p>
							</div>
						</div>

						<div class="grid grid-cols-1 sm:grid-cols-2 gap-4 text-xs">
							<div class="p-3.5 rounded-lg bg-neutral-950/60 border border-neutral-800/70">
								<span class="text-[11px] font-medium text-neutral-500 uppercase tracking-wider block mb-1">Username</span>
								<div class="flex items-center gap-2">
									<span class="font-bold text-neutral-100 text-sm">{data.account?.username || 'admin'}</span>
									{#if data.isOwner}
										<span class="inline-flex items-center gap-1 rounded-md bg-amber-950/80 border border-amber-500/50 px-2 py-0.5 text-[10px] font-bold uppercase tracking-wider text-amber-300">
											<Crown class="h-3 w-3" />
											Owner
										</span>
									{:else if data.account?.custom_role_name && data.account?.role !== 'admin'}
										<span class="rounded-md bg-emerald-950/80 border border-emerald-600/40 px-2 py-0.5 text-[10px] font-bold tracking-wider text-emerald-300">
											{data.account.custom_role_name}
										</span>
									{:else}
										<span class="rounded-md bg-emerald-950/80 border border-emerald-600/40 px-2 py-0.5 text-[10px] font-bold uppercase tracking-wider text-emerald-300">
											{data.account?.role || 'admin'}
										</span>
									{/if}
								</div>
							</div>

							<div class="p-3.5 rounded-lg bg-neutral-950/60 border border-neutral-800/70">
								<span class="text-[11px] font-medium text-neutral-500 uppercase tracking-wider block mb-1">Status</span>
								<div class="flex items-center gap-1.5 text-emerald-400">
									<ShieldCheck class="h-4 w-4" />
									<span class="font-medium text-neutral-200">
										{data.authDisabled ? 'Auth Bypassed' : 'Session Active'}
									</span>
								</div>
							</div>

							<div class="p-3.5 rounded-lg bg-neutral-950/60 border border-neutral-800/70">
								<span class="text-[11px] font-medium text-neutral-500 uppercase tracking-wider block mb-1">Active Sessions</span>
								<span class="font-medium text-neutral-200">
									{data.activeSessionsCount} active login session{data.activeSessionsCount === 1 ? '' : 's'}
								</span>
							</div>

							{#if data.account?.created_at}
								<div class="p-3.5 rounded-lg bg-neutral-950/60 border border-neutral-800/70">
									<span class="text-[11px] font-medium text-neutral-500 uppercase tracking-wider block mb-1">Member Since</span>
									<span class="font-medium text-neutral-300">
										{new Date(data.account.created_at).toLocaleDateString()}
									</span>
								</div>
							{/if}
						</div>
					</div>

					<!-- Change Password Card -->
					<div class="rounded-lg border border-neutral-800 bg-neutral-900/60 p-6 sm:p-8 backdrop-blur-xl shadow-xl">
						<div class="flex items-center gap-3 border-b border-neutral-800/80 pb-5 mb-6">
							<div class="flex h-10 w-10 items-center justify-center rounded-md bg-emerald-950/80 border border-emerald-600/40 text-emerald-400">
								<KeyRound class="h-5 w-5" />
							</div>
							<div>
								<h2 class="text-base font-bold text-white">Change Account Password</h2>
								<p class="text-xs text-neutral-400">Update your credentials with a new secure password</p>
							</div>
						</div>

						<!-- Success Message -->
						{#if clientSuccess || form?.success}
							<div class="mb-6 rounded-lg border border-emerald-600/40 bg-emerald-950/40 p-4 text-xs text-emerald-200 flex items-center gap-3">
								<CheckCircle2 class="h-5 w-5 shrink-0 text-emerald-400" />
								<span>{clientSuccess || form?.message || 'Password changed successfully!'}</span>
							</div>
						{/if}

						<!-- Error Message -->
						{#if clientError || form?.error}
							<div class="mb-6 rounded-lg border border-rose-800/80 bg-rose-950/60 p-4 text-xs text-rose-300 flex items-center gap-3">
								<AlertCircle class="h-5 w-5 shrink-0 text-rose-400" />
								<span>{clientError || form?.error}</span>
							</div>
						{/if}

						<form onsubmit={handleSubmit} class="space-y-5">
							<!-- Current Password -->
							<div>
								<label for="currentPassword" class="block text-xs font-semibold text-neutral-300 mb-1.5">
									Current Password *
								</label>
								<div class="relative">
									<Lock class="absolute left-3.5 top-1/2 -translate-y-1/2 h-4 w-4 text-neutral-500" />
									<input
										id="currentPassword"
										name="currentPassword"
										type={showCurrent ? 'text' : 'password'}
										required
										disabled={data.authDisabled}
										bind:value={currentPassword}
										placeholder="Enter current password"
										autocomplete="current-password"
										class="w-full rounded-md border border-neutral-700 bg-neutral-950 pl-10 pr-11 py-2.5 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 disabled:opacity-50 disabled:cursor-not-allowed"
									/>
									<button
										type="button"
										onclick={() => (showCurrent = !showCurrent)}
										disabled={data.authDisabled}
										class="absolute right-3 top-1/2 -translate-y-1/2 text-neutral-400 hover:text-neutral-200 focus:outline-none"
										title={showCurrent ? 'Hide password' : 'Show password'}
									>
										{#if showCurrent}
											<EyeOff class="h-4 w-4" />
										{:else}
											<Eye class="h-4 w-4" />
										{/if}
									</button>
								</div>
							</div>

							<!-- New Password -->
							<div>
								<label for="newPassword" class="block text-xs font-semibold text-neutral-300 mb-1.5">
									New Password * <span class="text-[11px] font-normal text-neutral-500">(minimum 6 characters)</span>
								</label>
								<div class="relative">
									<KeyRound class="absolute left-3.5 top-1/2 -translate-y-1/2 h-4 w-4 text-neutral-500" />
									<input
										id="newPassword"
										name="newPassword"
										type={showNew ? 'text' : 'password'}
										required
										minlength="6"
										disabled={data.authDisabled}
										bind:value={newPassword}
										placeholder="Enter new secure password"
										autocomplete="new-password"
										class="w-full rounded-md border border-neutral-700 bg-neutral-950 pl-10 pr-11 py-2.5 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 disabled:opacity-50 disabled:cursor-not-allowed"
									/>
									<button
										type="button"
										onclick={() => (showNew = !showNew)}
										disabled={data.authDisabled}
										class="absolute right-3 top-1/2 -translate-y-1/2 text-neutral-400 hover:text-neutral-200 focus:outline-none"
										title={showNew ? 'Hide password' : 'Show password'}
									>
										{#if showNew}
											<EyeOff class="h-4 w-4" />
										{:else}
											<Eye class="h-4 w-4" />
										{/if}
									</button>
								</div>
							</div>

							<!-- Confirm New Password -->
							<div>
								<label for="confirmPassword" class="block text-xs font-semibold text-neutral-300 mb-1.5">
									Confirm New Password *
								</label>
								<div class="relative">
									<KeyRound class="absolute left-3.5 top-1/2 -translate-y-1/2 h-4 w-4 text-neutral-500" />
									<input
										id="confirmPassword"
										name="confirmPassword"
										type={showConfirm ? 'text' : 'password'}
										required
										minlength="6"
										disabled={data.authDisabled}
										bind:value={confirmPassword}
										placeholder="Repeat new password"
										autocomplete="new-password"
										class="w-full rounded-md border border-neutral-700 bg-neutral-950 pl-10 pr-11 py-2.5 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 disabled:opacity-50 disabled:cursor-not-allowed {confirmPassword.length > 0 && !passwordsMatch ? 'border-rose-600 focus:border-rose-500 focus:ring-rose-500' : ''}"
									/>
									<button
										type="button"
										onclick={() => (showConfirm = !showConfirm)}
										disabled={data.authDisabled}
										class="absolute right-3 top-1/2 -translate-y-1/2 text-neutral-400 hover:text-neutral-200 focus:outline-none"
										title={showConfirm ? 'Hide password' : 'Show password'}
									>
										{#if showConfirm}
											<EyeOff class="h-4 w-4" />
										{:else}
											<Eye class="h-4 w-4" />
										{/if}
									</button>
								</div>
								{#if confirmPassword.length > 0 && !passwordsMatch}
									<p class="mt-1 text-[11px] text-rose-400">Passwords do not match</p>
								{/if}
							</div>

							<!-- Submit Button -->
							<div class="pt-2">
								<button
									type="submit"
									disabled={isSubmitting || data.authDisabled || !passwordsMatch || newPassword.length < 6}
									class="w-full sm:w-auto flex items-center justify-center gap-2 rounded-md bg-emerald-600 px-6 py-2.5 text-xs sm:text-sm font-semibold text-white shadow-lg shadow-emerald-600/30 transition hover:bg-emerald-500 active:scale-95 disabled:opacity-50 disabled:pointer-events-none cursor-pointer"
								>
									{#if isSubmitting}
										<div class="h-4 w-4 animate-spin rounded-full border-2 border-white border-t-transparent"></div>
										<span>Updating Password...</span>
									{:else}
										<Shield class="h-4 w-4" />
										<span>Update Password</span>
									{/if}
								</button>
							</div>
						</form>
					</div>

					<!-- Mobile Navigation Card -->
					<div class="rounded-lg border border-neutral-800 bg-neutral-900/60 p-6 sm:p-8 backdrop-blur-xl shadow-xl space-y-4">
						<div class="flex items-center gap-3 border-b border-neutral-800/80 pb-5">
							<div class="flex h-10 w-10 items-center justify-center rounded-md bg-emerald-950/80 border border-emerald-600/40 text-emerald-400">
								<Smartphone class="h-5 w-5" />
							</div>
							<div>
								<h2 class="text-base font-bold text-white">Mobile Interface & Navigation</h2>
								<p class="text-xs text-neutral-400">Customize the layout and feature suite on phone screens</p>
							</div>
						</div>

						<!-- Full Editing Tools Switch -->
						<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex items-center justify-between gap-4">
							<div class="space-y-0.5">
								<div class="flex items-center gap-2">
									<div class="text-xs font-semibold text-white">Enable Full Editing & Studio Features</div>
									{#if showMobileFullFeaturesSetting}
										<span class="px-1.5 py-0.5 rounded text-[10px] font-bold bg-emerald-500/20 text-emerald-300 border border-emerald-500/30">Active</span>
									{/if}
								</div>
								<div class="text-[11px] text-neutral-400 leading-relaxed max-w-xl">
									By default, Trax Vault on mobile is streamlined purely for listening (player, playlists, library). Turn this on to access all editing tools (The Fixer, MusicBrainz Tagger, LRC Maker Studio, Library Scanner, and Vault album editing) on phone screens.
								</div>
							</div>
							<label class="relative inline-flex items-center cursor-pointer shrink-0">
								<input
									type="checkbox"
									checked={showMobileFullFeaturesSetting}
									onchange={(e) => handleToggleMobileFullFeatures((e.target as HTMLInputElement).checked)}
									class="sr-only peer"
								/>
								<div class="w-11 h-6 bg-neutral-800 peer-focus:outline-none rounded-full peer peer-checked:after:translate-x-full peer-checked:after:border-white after:content-[''] after:absolute after:top-[2px] after:left-[2px] after:bg-white after:border-neutral-300 after:border after:rounded-full after:h-5 after:w-5 after:transition-all peer-checked:bg-emerald-600"></div>
							</label>
						</div>

						<!-- Top Header Switch -->
						<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex items-center justify-between gap-4">
							<div class="space-y-0.5">
								<div class="text-xs font-semibold text-white">Show Top Navbar on Mobile</div>
								<div class="text-[11px] text-neutral-400 leading-relaxed max-w-xl">
									Display the desktop top header on mobile screens. When turned off, Trax Vault uses bottom navigation for an app-like experience.
								</div>
							</div>
							<label class="relative inline-flex items-center cursor-pointer shrink-0">
								<input
									type="checkbox"
									checked={showMobileNavbarSetting}
									onchange={(e) => handleToggleMobileNavbar((e.target as HTMLInputElement).checked)}
									class="sr-only peer"
								/>
								<div class="w-11 h-6 bg-neutral-800 peer-focus:outline-none rounded-full peer peer-checked:after:translate-x-full peer-checked:after:border-white after:content-[''] after:absolute after:top-[2px] after:left-[2px] after:bg-white after:border-neutral-300 after:border after:rounded-full after:h-5 after:w-5 after:transition-all peer-checked:bg-emerald-600"></div>
							</label>
						</div>

						<!-- Native Android App Section -->
						<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex items-center justify-between gap-4">
							<div class="space-y-0.5">
								<div class="flex items-center gap-2">
									<div class="text-xs font-semibold text-white">Trax Vault Android App</div>
									{#if isNativeAndroidApp}
										<span class="px-1.5 py-0.5 rounded text-[10px] font-bold bg-emerald-500/20 text-emerald-300 border border-emerald-500/30">Native Client v{androidAppVersion}</span>
									{/if}
								</div>
								<div class="text-[11px] text-neutral-400 leading-relaxed max-w-xl">
									{#if isNativeAndroidApp}
										You are running inside the official Android app. Edge-to-edge immersion and background playback are active.
									{:else}
										Install the native Android app (.apk) for edge-to-edge full screen, zero collapsing browser URL bars, and background playback.
									{/if}
								</div>
							</div>
							{#if isNativeAndroidApp}
								<div class="flex items-center gap-2 shrink-0">
									<button
										type="button"
										onclick={forceReloadApp}
										disabled={isReloading}
										class="px-3 py-1.5 rounded-md bg-neutral-800 hover:bg-neutral-700 text-xs font-medium text-neutral-300 hover:text-white border border-neutral-700 transition cursor-pointer flex items-center gap-1.5 disabled:opacity-50"
										title="Force reload latest version and purge cached bundles"
									>
										<RefreshCw class="w-3.5 h-3.5 {isReloading ? 'animate-spin text-emerald-400' : ''}" />
										<span>{isReloading ? 'Reloading...' : 'Force Reload'}</span>
									</button>
									<button
										type="button"
										onclick={() => (window as any).TraxNative?.changeServerUrl()}
										class="px-3 py-1.5 rounded-md bg-neutral-800 hover:bg-neutral-700 text-xs font-medium text-emerald-400 border border-emerald-500/30 transition shrink-0 cursor-pointer"
									>
										Server URL
									</button>
								</div>
							{:else}
								<a
									href="https://forgejo.kapyhub.cz/vibe-development/trax-vault/releases/download/latest/trax-vault.apk"
									target="_blank"
									rel="noopener noreferrer"
									class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md bg-emerald-600 hover:bg-emerald-500 text-xs font-medium text-white transition shrink-0 shadow-lg shadow-emerald-950/40"
								>
									<Download class="w-3.5 h-3.5" />
									<span>Download APK</span>
								</a>
							{/if}
						</div>
					</div>

					<!-- Offline Storage & Downloads Card -->
					<div class="rounded-lg border border-neutral-800 bg-neutral-900/60 p-6 sm:p-8 backdrop-blur-xl shadow-xl space-y-4">
						<div class="flex items-center gap-3 border-b border-neutral-800/80 pb-5">
							<div class="flex h-10 w-10 items-center justify-center rounded-md bg-emerald-950/80 border border-emerald-600/40 text-emerald-400">
								<ArrowDownCircle class="h-5 w-5" />
							</div>
							<div>
								<h2 class="text-base font-bold text-white">Offline Music & Storage</h2>
								<p class="text-xs text-neutral-400">Manage downloaded songs and audio files stored directly on this device</p>
							</div>
						</div>

						<!-- Storage Meter -->
						<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex flex-wrap items-center justify-between gap-4">
							<div class="space-y-0.5">
								<div class="text-xs font-semibold text-white">Device Offline Storage Used</div>
								<div class="text-[11px] text-neutral-400 max-w-xl leading-relaxed">
									Audio files, synchronized teleprompter lyrics, and album covers are cached in device storage for 100% offline playback with zero mobile data.
								</div>
							</div>
							<div class="flex items-center gap-3">
								<div class="text-right">
									<div class="text-sm font-bold text-emerald-400 font-mono">{formatBytes(offlineStorage.offlineStorageBytes)}</div>
									<div class="text-[10px] text-neutral-500 font-mono">{offlineStorage.downloadedTrackIds.size} songs</div>
								</div>
								{#if offlineStorage.downloadedTrackIds.size > 0}
									<button
										type="button"
										onclick={async () => {
											const confirmed = await confirmAction({
												title: 'Clear Offline Storage',
												message: 'Delete all downloaded songs from this device? This will free up storage immediately.',
												confirmText: 'Clear All'
											});
											if (confirmed) {
												await offlineStorage.clearAllOfflineMusic();
											}
										}}
										class="px-2.5 py-1.5 rounded-md bg-rose-950/40 hover:bg-rose-950/80 text-rose-300 border border-rose-800/40 text-xs font-medium transition cursor-pointer flex items-center gap-1.5"
									>
										<Trash2 class="w-3.5 h-3.5" />
										<span>Clear Storage</span>
									</button>
								{/if}
							</div>
						</div>

						<!-- Download Quality Selector -->
						<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex flex-wrap items-center justify-between gap-4">
							<div class="space-y-0.5">
								<div class="text-xs font-semibold text-white">Preferred Download Audio Quality</div>
								<div class="text-[11px] text-neutral-400 max-w-xl leading-relaxed">
									Choose quality for future offline downloads. Space Saver mode (128k MP3) saves up to 85% phone storage.
								</div>
							</div>
							<CustomSelect
								value={offlineStorage.downloadQuality}
								onchange={(val) => offlineStorage.setDownloadQuality(String(val) as any)}
								options={[
									{ value: 'original', label: 'Original Lossless (FLAC/Source)' },
									{ value: '320', label: '320 kbps MP3 (High Fidelity)' },
									{ value: '192', label: '192 kbps MP3 (Balanced)' },
									{ value: '128', label: '128 kbps MP3 (Space Saver)' }
								]}
							/>
						</div>
					</div>
				</div>

			<!-- TAB: APPEARANCE & THEME -->
			{:else if activeTab === 'appearance'}
				<div class="space-y-6">
					<!-- Appearance & Theme Customizer -->
					<div class="rounded-lg border border-neutral-800 bg-neutral-900/60 p-6 sm:p-8 backdrop-blur-xl shadow-xl space-y-5">
						<div class="flex items-center justify-between gap-3 border-b border-neutral-800/80 pb-4">
							<div class="flex items-center gap-3">
								<div class="flex h-10 w-10 items-center justify-center rounded-md bg-emerald-950/80 border border-emerald-600/40 text-emerald-400">
									<Palette class="h-5 w-5" />
								</div>
								<div>
									<h2 class="text-base font-bold text-white">Appearance &amp; Theme</h2>
									<p class="text-xs text-neutral-400">Customize accent color, surface, corner radius, blur &amp; UI scale</p>
								</div>
							</div>
							<button
								type="button"
								onclick={() => theme.reset()}
								class="inline-flex items-center gap-1.5 rounded-xl bg-neutral-950 hover:bg-neutral-800 border border-neutral-800 px-3 py-1.5 text-xs font-semibold text-neutral-300 hover:text-white transition cursor-pointer"
							>
								<RotateCcw class="w-3.5 h-3.5" />
								<span>Reset</span>
							</button>
						</div>

						<!-- 1-Click Theme Presets -->
						<div class="space-y-2">
							<div class="text-xs font-semibold text-neutral-300">Theme Presets</div>
							<div class="flex flex-wrap gap-2">
								{#each THEME_PRESETS as preset (preset.id)}
									{@const isSelected = theme.config.surface === preset.surface && theme.config.accent === preset.accent}
									<button
										type="button"
										onclick={() => theme.update({ surface: preset.surface, accent: preset.accent })}
										class="flex items-center gap-2 rounded-xl px-3 py-1.5 text-xs font-semibold border transition cursor-pointer {isSelected
											? 'bg-emerald-950/70 border-emerald-500 text-white'
											: 'bg-neutral-950/70 border-neutral-800 text-neutral-400 hover:text-white hover:border-neutral-700'}"
									>
										<span
											class="relative flex items-center justify-center w-4 h-4 rounded-md border border-white/25 shrink-0"
											style="background: {SURFACE_PRESETS[preset.surface].swatch}"
										>
											<span
												class="w-2 h-2 rounded-full"
												style="background: {ACCENT_PRESETS[preset.accent].swatch}"
											></span>
										</span>
										<span>{preset.label}</span>
									</button>
								{/each}
							</div>
						</div>

						<!-- Accent Color -->
						<div class="space-y-2">
							<div class="text-xs font-semibold text-neutral-300">Accent Color</div>
							<div class="flex flex-wrap gap-2">
								{#each Object.entries(ACCENT_PRESETS) as [key, preset]}
									<button
										type="button"
										onclick={() => theme.update({ accent: key as AccentPreset })}
										class="flex items-center gap-2 rounded-xl px-3 py-1.5 text-xs font-semibold border transition cursor-pointer {theme.config.accent === key
											? 'bg-emerald-950/70 border-emerald-500 text-white'
											: 'bg-neutral-950/70 border-neutral-800 text-neutral-400 hover:text-white hover:border-neutral-700'}"
									>
										<span class="w-3.5 h-3.5 rounded-full border border-white/25 shrink-0" style="background: {preset.swatch}"></span>
										<span>{preset.label}</span>
									</button>
								{/each}
							</div>
						</div>

						<!-- Surface / Background -->
						<div class="space-y-2">
							<div class="text-xs font-semibold text-neutral-300">Surface Background</div>
							<div class="flex flex-wrap gap-2">
								{#each Object.entries(SURFACE_PRESETS) as [key, preset]}
									<button
										type="button"
										onclick={() => theme.update({ surface: key as SurfacePreset })}
										class="flex items-center gap-2 rounded-xl px-3 py-1.5 text-xs font-semibold border transition cursor-pointer {theme.config.surface === key
											? 'bg-emerald-950/70 border-emerald-500 text-white'
											: 'bg-neutral-950/70 border-neutral-800 text-neutral-400 hover:text-white hover:border-neutral-700'}"
									>
										<span class="w-3.5 h-3.5 rounded-md border border-white/25 shrink-0" style="background: {preset.swatch}"></span>
										<span>{preset.label}</span>
									</button>
								{/each}
							</div>
						</div>

						<!-- Corners, Glass Blur & UI Scale -->
						<div class="grid grid-cols-1 md:grid-cols-3 gap-4 pt-1">
							<div class="space-y-2">
								<div class="text-xs font-semibold text-neutral-300">Corner Radius</div>
								<div class="flex flex-wrap gap-1.5">
									{#each Object.entries(RADIUS_PRESETS) as [key, preset]}
										<button
											type="button"
											onclick={() => theme.update({ radius: key as RadiusPreset })}
											class="rounded-xl px-2.5 py-1.5 text-xs font-semibold border transition cursor-pointer {theme.config.radius === key
												? 'bg-emerald-950/70 border-emerald-500 text-emerald-300'
												: 'bg-neutral-950/70 border-neutral-800 text-neutral-400 hover:text-white'}"
										>
											{preset.label}
										</button>
									{/each}
								</div>
							</div>

							<div class="space-y-2">
								<div class="text-xs font-semibold text-neutral-300">Glass Blur</div>
								<div class="flex flex-wrap gap-1.5">
									{#each Object.entries(BLUR_PRESETS) as [key, preset]}
										<button
											type="button"
											onclick={() => theme.update({ blur: key as BlurPreset })}
											class="rounded-xl px-2.5 py-1.5 text-xs font-semibold border transition cursor-pointer {theme.config.blur === key
												? 'bg-emerald-950/70 border-emerald-500 text-emerald-300'
												: 'bg-neutral-950/70 border-neutral-800 text-neutral-400 hover:text-white'}"
										>
											{preset.label}
										</button>
									{/each}
								</div>
							</div>

							<div class="space-y-2">
								<div class="text-xs font-semibold text-neutral-300">UI Scale</div>
								<div class="flex flex-wrap gap-1.5">
									{#each Object.entries(SCALE_PRESETS) as [key, preset]}
										<button
											type="button"
											onclick={() => theme.update({ scale: key as ScalePreset })}
											class="rounded-xl px-2.5 py-1.5 text-xs font-semibold border transition cursor-pointer {theme.config.scale === key
												? 'bg-emerald-950/70 border-emerald-500 text-emerald-300'
												: 'bg-neutral-950/70 border-neutral-800 text-neutral-400 hover:text-white'}"
										>
											{preset.label}
										</button>
									{/each}
								</div>
							</div>
						</div>
					</div>
				</div>

			<!-- TAB 3: SUBSONIC & STREAMING -->
			{:else if activeTab === 'subsonic'}
				<div class="rounded-lg border border-neutral-800 bg-neutral-900/60 p-6 sm:p-8 backdrop-blur-xl shadow-xl space-y-6">
					<div class="flex items-center gap-3 border-b border-neutral-800/80 pb-5">
						<div class="flex h-10 w-10 items-center justify-center rounded-md bg-purple-950/80 border border-purple-500/40 text-purple-400">
							<Radio class="h-5 w-5" />
						</div>
						<div>
							<h2 class="text-base font-bold text-white">Subsonic &amp; OpenSubsonic Streaming</h2>
							<p class="text-xs text-neutral-400">Connect Symfonium, Feishin, DSub, and third-party mobile &amp; desktop clients</p>
						</div>
					</div>

					<!-- Server Connection URL -->
					<div class="space-y-2">
						<div class="flex items-center justify-between">
							<span class="text-xs font-semibold text-neutral-300">Server Connection URL</span>
							<span class="text-[11px] text-emerald-400 font-medium">Standard Base URL</span>
						</div>
						<div class="flex items-center justify-between gap-2 font-mono text-xs sm:text-sm text-neutral-200 bg-neutral-950 p-3 rounded-lg border border-neutral-800">
							<span class="truncate select-all">{data.serverBaseUrl}</span>
							<button
								type="button"
								onclick={copyServerUrl}
								class="px-3 py-1.5 rounded-md bg-neutral-800 hover:bg-neutral-700 text-xs font-semibold text-neutral-200 hover:text-white transition cursor-pointer flex items-center gap-1.5 shrink-0"
								title="Copy Server URL"
							>
								{#if copiedServerUrl}
									<Check class="h-3.5 w-3.5 text-emerald-400" />
									<span class="text-emerald-400">Copied</span>
								{:else}
									<Copy class="h-3.5 w-3.5" />
									<span>Copy</span>
								{/if}
							</button>
						</div>
						<p class="text-[11px] text-neutral-400 leading-relaxed">
							Enter this exact URL in Symfonium, Feishin, DSub, or other Subsonic clients. Clients automatically communicate with the streaming API without having to append <code class="text-neutral-300">/rest</code>.
						</p>
					</div>

					<!-- Credentials Notice -->
					<div class="p-4 rounded-lg bg-neutral-950/80 border border-neutral-800 space-y-2">
						<div class="flex items-center gap-2 text-xs font-semibold text-white">
							<ShieldCheck class="w-4 h-4 text-emerald-400" />
							<span>Standard Account Credentials</span>
						</div>
						<p class="text-[11px] text-neutral-400 leading-relaxed">
							Log into your Subsonic client using your standard Trax Vault username (<strong class="text-neutral-200">{data.account?.username}</strong>) and your account password. There is no separate password or setup needed.
						</p>
					</div>

					<!-- Streaming Capabilities Grid -->
					<div class="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-2">
						<div class="p-3 rounded-md bg-neutral-950/50 border border-neutral-800/70 text-xs">
							<div class="font-semibold text-neutral-200 flex items-center gap-2">
								<Music class="w-3.5 h-3.5 text-emerald-400" />
								<span>Lossless Audio Streaming</span>
							</div>
							<p class="text-[11px] text-neutral-400 mt-1">FLAC, ALAC, WAV, and MP3 streaming with HTTP 206 byte-seeking</p>
						</div>

						<div class="p-3 rounded-md bg-neutral-950/50 border border-neutral-800/70 text-xs">
							<div class="font-semibold text-neutral-200 flex items-center gap-2">
								<Radio class="w-3.5 h-3.5 text-purple-400" />
								<span>Karaoke Synced Lyrics</span>
							</div>
							<p class="text-[11px] text-neutral-400 mt-1">Millisecond-timed structured lyrics via OpenSubsonic <code class="text-neutral-300">getLyricsBySongId</code></p>
						</div>

						<div class="p-3 rounded-md bg-neutral-950/50 border border-neutral-800/70 text-xs">
							<div class="font-semibold text-neutral-200 flex items-center gap-2">
								<Heart class="w-3.5 h-3.5 text-rose-400" />
								<span>Playlists &amp; Favorites</span>
							</div>
							<p class="text-[11px] text-neutral-400 mt-1">Full 2-way playlist sync and track/album starring</p>
						</div>

						<div class="p-3 rounded-md bg-neutral-950/50 border border-neutral-800/70 text-xs">
							<div class="font-semibold text-neutral-200 flex items-center gap-2">
								<User class="w-3.5 h-3.5 text-cyan-400" />
								<span>Artist Metadata &amp; Artwork</span>
							</div>
							<p class="text-[11px] text-neutral-400 mt-1">Cached Cover Art Archive covers and artist photography</p>
						</div>

						<div class="p-3 rounded-md bg-neutral-950/50 border border-neutral-800/70 text-xs sm:col-span-2">
							<div class="font-semibold text-neutral-200 flex items-center gap-2">
								<Zap class="w-3.5 h-3.5 text-amber-400" />
								<span>On-the-Fly Audio Transcoding</span>
							</div>
							<p class="text-[11px] text-neutral-400 mt-1">Automatic real-time transcoding (MP3/Opus at 128k, 192k, 256k, 320k) for low-bandwidth cellular streaming and space-saving phone offline storage.</p>
						</div>
					</div>

					<!-- Symfonium & Client Sync Guidance Collapsible -->
					<div class="pt-2 border-t border-neutral-800/60">
						<button
							type="button"
							onclick={() => (showSubsonicCacheTips = !showSubsonicCacheTips)}
							class="w-full flex items-center justify-between text-left text-neutral-300 hover:text-white transition py-2 cursor-pointer group"
						>
							<span class="flex items-center gap-2 font-semibold text-xs text-purple-400 group-hover:text-purple-300">
								<Smartphone class="h-4 w-4" />
								Symfonium Sync &amp; Offline Cache Tips
							</span>
							<ChevronDown class="h-4 w-4 text-neutral-500 transition-transform duration-200 {showSubsonicCacheTips ? 'rotate-180' : ''}" />
						</button>

						{#if showSubsonicCacheTips}
							<div class="mt-2 rounded-lg bg-neutral-950/90 border border-neutral-800 p-4 space-y-3 text-xs text-neutral-400 animate-in fade-in duration-150">
								<div>
									<p class="font-semibold text-neutral-200 mb-1">🎵 Updating Synced Lyrics (.lrc) &amp; Tags</p>
									<p class="leading-relaxed text-[11px]">
										Symfonium caches lyrics in its <span class="text-neutral-200">Media Info Cache</span>. For streaming tracks, go to 
										<span class="text-purple-300 font-semibold">Settings → Advanced → Clear media info cache</span>, then tap <span class="text-purple-300 font-semibold">Sync</span> to immediately fetch fresh lyrics from Trax Vault.
									</p>
								</div>

								<div class="pt-2.5 border-t border-neutral-800/60">
									<p class="font-semibold text-neutral-200 mb-1">⚡ Space-Saving Phone Downloads &amp; Transcoding</p>
									<p class="leading-relaxed text-[11px]">
										To save storage space on your phone, configure <span class="text-purple-300 font-semibold">Settings → Media Provider → Transcoding</span> in Symfonium or other Subsonic players:
									</p>
									<ul class="list-disc list-inside mt-1.5 space-y-1 text-neutral-400 text-[11px]">
										<li>Set <span class="text-neutral-200">Max download bitrate</span> to <span class="text-emerald-400 font-semibold">128 kbps</span> or <span class="text-emerald-400 font-semibold">192 kbps</span> MP3/Opus.</li>
										<li>Set <span class="text-neutral-200">Max streaming bitrate (Cellular)</span> to <span class="text-amber-400 font-semibold">128 kbps</span> for bad/slow cellular connections.</li>
										<li>Trax Vault will transcode on-the-fly and cache transcoded files on the server for instant delivery.</li>
									</ul>
								</div>

								<div class="pt-2.5 border-t border-neutral-800/60">
									<p class="font-semibold text-neutral-200 mb-1">💾 Refreshing Offline Downloaded Songs</p>
									<p class="leading-relaxed text-[11px]">
										Subsonic mobile players do not overwrite downloaded audio files automatically to prevent unexpected mobile data use. To refresh an offline song:
									</p>
									<ul class="list-disc list-inside mt-1.5 space-y-1 text-neutral-400 text-[11px]">
										<li>Tap the 3-dot menu on the song or album → <span class="text-neutral-200">Remove from cache</span></li>
										<li>Tap 3-dot menu → <span class="text-neutral-200">Download</span> to re-download the updated audio &amp; lyrics</li>
										<li>Or configure <span class="text-purple-300 font-semibold">Settings → Offline and cache → Automatic offline cache</span> for auto-maintenance on sync.</li>
									</ul>
								</div>

								<div class="pt-2 border-t border-neutral-800/60 text-[10px] text-neutral-500">
									💡 Trax Vault automatically supplies <code class="text-neutral-400">ETag</code>, <code class="text-neutral-400">Last-Modified</code>, and updates <code class="text-neutral-400">lastScan</code> whenever you edit tags or lyrics so Symfonium and Feishin always know when library items change.
								</div>
							</div>
						{/if}
					</div>
				</div>

			<!-- TAB 4: SYSTEM INFORMATION -->
			{:else if activeTab === 'system' && data.permissions?.manage_system}
				<div class="rounded-lg border border-neutral-800 bg-neutral-900/60 p-6 sm:p-8 backdrop-blur-xl shadow-xl space-y-5">
					<div class="flex items-center gap-3 border-b border-neutral-800/80 pb-5">
						<div class="flex h-10 w-10 items-center justify-center rounded-md bg-neutral-800 border border-neutral-700 text-emerald-400">
							<HardDrive class="h-5 w-5" />
						</div>
						<div>
							<h2 class="text-base font-bold text-white">System Information</h2>
							<p class="text-xs text-neutral-400">Vault environment, versions, and filesystem storage paths</p>
						</div>
					</div>

					<div class="grid grid-cols-1 sm:grid-cols-2 gap-4 text-xs">
						<div class="p-3.5 rounded-lg bg-neutral-950/60 border border-neutral-800/70 space-y-2">
							<div class="flex items-center justify-between gap-2">
								<span class="text-[11px] font-medium text-neutral-500 uppercase tracking-wider block">Application Version</span>
								<button
									type="button"
									onclick={forceReloadApp}
									disabled={isReloading}
									class="inline-flex items-center gap-1 text-[11px] font-semibold text-emerald-400 hover:text-emerald-300 disabled:opacity-50 cursor-pointer"
									title="Purge cached bundles and reload newest version"
								>
									<RefreshCw class="w-3 h-3 {isReloading ? 'animate-spin' : ''}" />
									<span>{isReloading ? 'Reloading...' : 'Force Reload'}</span>
								</button>
							</div>
							<div class="space-y-1">
								<div class="flex items-center gap-2 font-mono">
									<span class="rounded-md bg-emerald-950/80 border border-emerald-600/40 px-2 py-0.5 text-xs font-bold text-emerald-300">
										Server: v{data.versionInfo.appVersion}
									</span>
									<span class="text-[11px] text-neutral-400">schema {data.versionInfo.schemaVersion}</span>
								</div>
								{#if isNativeAndroidApp && androidAppVersion}
									<div class="flex items-center gap-2 font-mono text-[11px]">
										<span class="rounded-md bg-blue-950/80 border border-blue-600/40 px-2 py-0.5 font-bold text-blue-300">
											App Client: v{androidAppVersion}
										</span>
									</div>
								{/if}
							</div>
							<p class="text-[10px] text-neutral-400 leading-normal">
								Server container is v{data.versionInfo.appVersion}. {#if isNativeAndroidApp}Installed Android APK is v{androidAppVersion}. {/if}Tap Force Reload to clear cached code and load newest version.
							</p>
						</div>

						<div class="p-3.5 rounded-lg bg-neutral-950/60 border border-neutral-800/70 space-y-1">
							<span class="text-[11px] font-medium text-neutral-500 uppercase tracking-wider block">Environment</span>
							<span class="font-mono text-neutral-200 uppercase text-xs">{data.env.nodeEnv}</span>
						</div>

						<div class="sm:col-span-2 p-3.5 rounded-lg bg-neutral-950/60 border border-neutral-800/70 space-y-1">
							<span class="text-[11px] font-medium text-neutral-500 uppercase tracking-wider block">Database Storage</span>
							<div class="flex items-center gap-2 font-mono text-xs text-neutral-300 break-all">
								<Layers class="h-4 w-4 shrink-0 text-emerald-400" />
								<span>{data.env.dataDir}/traxvault.db</span>
							</div>
						</div>

						<div class="sm:col-span-2 p-3.5 rounded-lg bg-neutral-950/60 border border-neutral-800/70 space-y-1">
							<span class="text-[11px] font-medium text-neutral-500 uppercase tracking-wider block">Music Library Folder</span>
							<div class="flex items-center gap-2 font-mono text-xs text-neutral-300 break-all">
								<Folder class="h-4 w-4 shrink-0 text-emerald-400" />
								<span>{data.env.musicDir}</span>
							</div>
						</div>

						{#if data.versionInfo.metadata.migrated_from}
							<div class="sm:col-span-2 p-3.5 rounded-lg bg-neutral-950/60 border border-neutral-800/70 space-y-1">
								<span class="text-[11px] font-medium text-neutral-500 uppercase tracking-wider block">Migration Bridge</span>
								<span class="font-mono text-emerald-400 text-xs">Upgraded from v{data.versionInfo.metadata.migrated_from}</span>
							</div>
						{/if}
					</div>

					<!-- Mobile Navigation Preferences (System Tab) -->
					<div class="pt-5 border-t border-neutral-800/80 space-y-3">
						<div class="flex items-center gap-2">
							<Smartphone class="w-4 h-4 text-emerald-400" />
							<span class="text-xs font-bold text-white uppercase tracking-wider">Mobile Interface & Feature Suite</span>
						</div>

						<!-- Full Editing Tools Switch -->
						<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex items-center justify-between gap-4">
							<div class="space-y-0.5">
								<div class="flex items-center gap-2">
									<div class="text-xs font-semibold text-white">Enable Full Editing & Studio Features</div>
									{#if showMobileFullFeaturesSetting}
										<span class="px-1.5 py-0.5 rounded text-[10px] font-bold bg-emerald-500/20 text-emerald-300 border border-emerald-500/30">Active</span>
									{/if}
								</div>
								<div class="text-[11px] text-neutral-400 leading-relaxed max-w-xl">
									By default, Trax Vault on mobile is streamlined purely for listening. Turn this on to access all editing tools (The Fixer, MusicBrainz Tagger, LRC Maker Studio, Library Scanner, and Vault album editing) on phone screens.
								</div>
							</div>
							<label class="relative inline-flex items-center cursor-pointer shrink-0">
								<input
									type="checkbox"
									checked={showMobileFullFeaturesSetting}
									onchange={(e) => handleToggleMobileFullFeatures((e.target as HTMLInputElement).checked)}
									class="sr-only peer"
								/>
								<div class="w-11 h-6 bg-neutral-800 peer-focus:outline-none rounded-full peer peer-checked:after:translate-x-full peer-checked:after:border-white after:content-[''] after:absolute after:top-[2px] after:left-[2px] after:bg-white after:border-neutral-300 after:border after:rounded-full after:h-5 after:w-5 after:transition-all peer-checked:bg-emerald-600"></div>
							</label>
						</div>

						<!-- Top Header Switch -->
						<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex items-center justify-between gap-4">
							<div class="space-y-0.5">
								<div class="text-xs font-semibold text-white">Show Top Navbar on Mobile</div>
								<div class="text-[11px] text-neutral-400 leading-relaxed max-w-xl">
									Display the desktop top header on mobile screens. When turned off, Trax Vault uses bottom navigation for an app-like experience.
								</div>
							</div>
							<label class="relative inline-flex items-center cursor-pointer shrink-0">
								<input
									type="checkbox"
									checked={showMobileNavbarSetting}
									onchange={(e) => handleToggleMobileNavbar((e.target as HTMLInputElement).checked)}
									class="sr-only peer"
								/>
								<div class="w-11 h-6 bg-neutral-800 peer-focus:outline-none rounded-full peer peer-checked:after:translate-x-full peer-checked:after:border-white after:content-[''] after:absolute after:top-[2px] after:left-[2px] after:bg-white after:border-neutral-300 after:border after:rounded-full after:h-5 after:w-5 after:transition-all peer-checked:bg-emerald-600"></div>
							</label>
						</div>

						<!-- Native Android App Section -->
						<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex items-center justify-between gap-4">
							<div class="space-y-0.5">
								<div class="flex items-center gap-2">
									<div class="text-xs font-semibold text-white">Trax Vault Android App</div>
									{#if isNativeAndroidApp}
										<span class="px-1.5 py-0.5 rounded text-[10px] font-bold bg-emerald-500/20 text-emerald-300 border border-emerald-500/30">Native Client v{androidAppVersion}</span>
									{/if}
								</div>
								<div class="text-[11px] text-neutral-400 leading-relaxed max-w-xl">
									{#if isNativeAndroidApp}
										You are running inside the official Android app. Edge-to-edge immersion and background playback are active.
									{:else}
										Install the native Android app (.apk) for edge-to-edge full screen, zero collapsing browser URL bars, and background playback.
									{/if}
								</div>
							</div>
							{#if isNativeAndroidApp}
								<div class="flex items-center gap-2 shrink-0">
									<button
										type="button"
										onclick={forceReloadApp}
										disabled={isReloading}
										class="px-3 py-1.5 rounded-md bg-neutral-800 hover:bg-neutral-700 text-xs font-medium text-neutral-300 hover:text-white border border-neutral-700 transition cursor-pointer flex items-center gap-1.5 disabled:opacity-50"
										title="Force reload latest version and purge cached bundles"
									>
										<RefreshCw class="w-3.5 h-3.5 {isReloading ? 'animate-spin text-emerald-400' : ''}" />
										<span>{isReloading ? 'Reloading...' : 'Force Reload'}</span>
									</button>
									<button
										type="button"
										onclick={() => (window as any).TraxNative?.changeServerUrl()}
										class="px-3 py-1.5 rounded-md bg-neutral-800 hover:bg-neutral-700 text-xs font-medium text-emerald-400 border border-emerald-500/30 transition shrink-0 cursor-pointer"
									>
										Server URL
									</button>
								</div>
							{:else}
								<a
									href="https://forgejo.kapyhub.cz/vibe-development/trax-vault/releases/download/latest/trax-vault.apk"
									target="_blank"
									rel="noopener noreferrer"
									class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md bg-emerald-600 hover:bg-emerald-500 text-xs font-medium text-white transition shrink-0 shadow-lg shadow-emerald-950/40"
								>
									<Download class="w-3.5 h-3.5" />
									<span>Download APK</span>
								</a>
							{/if}
						</div>
					</div>

					<!-- Offline Storage & Downloads Card -->
					<div class="rounded-lg border border-neutral-800 bg-neutral-900/60 p-6 sm:p-8 backdrop-blur-xl shadow-xl space-y-4">
						<div class="flex items-center gap-3 border-b border-neutral-800/80 pb-5">
							<div class="flex h-10 w-10 items-center justify-center rounded-md bg-emerald-950/80 border border-emerald-600/40 text-emerald-400">
								<ArrowDownCircle class="h-5 w-5" />
							</div>
							<div>
								<h2 class="text-base font-bold text-white">Offline Music & Storage</h2>
								<p class="text-xs text-neutral-400">Manage downloaded songs and audio files stored directly on this device</p>
							</div>
						</div>

						<!-- Storage Meter -->
						<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex flex-wrap items-center justify-between gap-4">
							<div class="space-y-0.5">
								<div class="text-xs font-semibold text-white">Device Offline Storage Used</div>
								<div class="text-[11px] text-neutral-400 max-w-xl leading-relaxed">
									Audio files, synchronized teleprompter lyrics, and album covers are cached in device storage for 100% offline playback with zero mobile data.
								</div>
							</div>
							<div class="flex items-center gap-3">
								<div class="text-right">
									<div class="text-sm font-bold text-emerald-400 font-mono">{formatBytes(offlineStorage.offlineStorageBytes)}</div>
									<div class="text-[10px] text-neutral-500 font-mono">{offlineStorage.downloadedTrackIds.size} songs</div>
								</div>
								{#if offlineStorage.downloadedTrackIds.size > 0}
									<button
										type="button"
										onclick={async () => {
											const confirmed = await confirmAction({
												title: 'Clear Offline Storage',
												message: 'Delete all downloaded songs from this device? This will free up storage immediately.',
												confirmText: 'Clear All'
											});
											if (confirmed) {
												await offlineStorage.clearAllOfflineMusic();
											}
										}}
										class="px-2.5 py-1.5 rounded-md bg-rose-950/40 hover:bg-rose-950/80 text-rose-300 border border-rose-800/40 text-xs font-medium transition cursor-pointer flex items-center gap-1.5"
									>
										<Trash2 class="w-3.5 h-3.5" />
										<span>Clear Storage</span>
									</button>
								{/if}
							</div>
						</div>

						<!-- Download Quality Selector -->
						<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex flex-wrap items-center justify-between gap-4">
							<div class="space-y-0.5">
								<div class="text-xs font-semibold text-white">Preferred Download Audio Quality</div>
								<div class="text-[11px] text-neutral-400 max-w-xl leading-relaxed">
									Choose quality for future offline downloads. Space Saver mode (128k MP3) saves up to 85% phone storage.
								</div>
							</div>
							<CustomSelect
								value={offlineStorage.downloadQuality}
								onchange={(val) => offlineStorage.setDownloadQuality(String(val) as any)}
								options={[
									{ value: 'original', label: 'Original Lossless (FLAC/Source)' },
									{ value: '320', label: '320 kbps MP3 (High Fidelity)' },
									{ value: '192', label: '192 kbps MP3 (Balanced)' },
									{ value: '128', label: '128 kbps MP3 (Space Saver)' }
								]}
							/>
						</div>

						<!-- Music Requests Tab Toggle -->
						{#if data.permissions?.manage_system || data.authDisabled}
							<div class="p-4 rounded-lg bg-neutral-950/60 border border-neutral-800/70 flex flex-wrap items-center justify-between gap-4">
								<div class="space-y-0.5">
									<div class="text-xs font-semibold text-white">Music Requests Tab</div>
									<div class="text-[11px] text-neutral-400 max-w-xl leading-relaxed">
										{#if data.requestsDisabledByEnv}
											Locked off via <code class="text-amber-300">DISABLE_REQUESTS=true</code> environment variable.
										{:else}
											Allow users and admins to submit song/album requests with reference URLs in the Requests tab.
										{/if}
									</div>
								</div>
								<label class="inline-flex items-center cursor-pointer shrink-0 {data.requestsDisabledByEnv ? 'opacity-50 cursor-not-allowed' : ''}">
									<input
										type="checkbox"
										checked={requestsEnabled}
										disabled={togglingRequests || data.requestsDisabledByEnv}
										onchange={(e) => toggleRequestsFeature(e.currentTarget.checked)}
										class="sr-only peer"
									/>
									<div class="w-10 h-5 bg-neutral-800 border border-neutral-700 rounded-full peer peer-checked:bg-emerald-500 peer-checked:border-emerald-400 relative transition-colors after:content-[''] after:absolute after:top-0.5 after:left-0.5 after:w-4 after:h-4 after:bg-white after:rounded-full after:transition-all peer-checked:after:translate-x-5"></div>
								</label>
							</div>
						{/if}
					</div>
				</div>
			{/if}
		</div>
	</div>

	<!-- Add User Modal -->
	{#if showAddUserModal}
		<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm">
			<div class="w-full max-w-md rounded-lg border border-neutral-800 bg-neutral-900 p-6 shadow-2xl space-y-5 animate-in fade-in zoom-in-95 duration-150">
				<div class="flex items-center justify-between border-b border-neutral-800 pb-4">
					<div class="flex items-center gap-2.5">
						<div class="flex h-9 w-9 items-center justify-center rounded-md bg-emerald-950 border border-emerald-600/40 text-emerald-400">
							<UserPlus class="h-5 w-5" />
						</div>
						<h3 class="text-base font-bold text-white">Create User Account</h3>
					</div>
					<button
						type="button"
						onclick={() => (showAddUserModal = false)}
						class="rounded-lg p-1 text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer"
					>
						<X class="h-5 w-5" />
					</button>
				</div>

				{#if addUserError}
					<div class="rounded-md border border-rose-800/80 bg-rose-950/60 p-3 text-xs text-rose-300 flex items-center gap-2">
						<AlertCircle class="h-4 w-4 shrink-0 text-rose-400" />
						<span>{addUserError}</span>
					</div>
				{/if}

				<form onsubmit={handleAddUser} class="space-y-4">
					<div>
						<label for="modalUsername" class="block text-xs font-semibold text-neutral-300 mb-1">
							Username *
						</label>
						<input
							id="modalUsername"
							type="text"
							required
							minlength="3"
							maxlength="32"
							bind:value={newUsername}
							placeholder="e.g. listener42"
							class="w-full rounded-md border border-neutral-700 bg-neutral-950 px-3.5 py-2 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
						/>
						<p class="mt-1 text-[11px] text-neutral-500">3-32 characters (letters, numbers, underscores, hyphens)</p>
					</div>

					<div>
						<label for="modalPassword" class="block text-xs font-semibold text-neutral-300 mb-1">
							Password *
						</label>
						<input
							id="modalPassword"
							type="password"
							required
							minlength="6"
							bind:value={newUserPassword}
							placeholder="Minimum 6 characters"
							class="w-full rounded-md border border-neutral-700 bg-neutral-950 px-3.5 py-2 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
						/>
					</div>

					<div>
						<label for="modalRole" class="block text-xs font-semibold text-neutral-300 mb-1">
							Role &amp; Permissions
						</label>
						<CustomSelect
							id="modalRole"
							bind:value={newUserRoleSelection}
							class="w-full"
							options={assignableRoleOptions}
						/>
					</div>

					<div class="flex items-center justify-end gap-2.5 pt-3 border-t border-neutral-800">
						<button
							type="button"
							onclick={() => (showAddUserModal = false)}
							class="rounded-md px-4 py-2 text-xs font-medium text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer"
						>
							Cancel
						</button>
						<button
							type="submit"
							disabled={isAddingUser || newUsername.trim().length < 3 || newUserPassword.length < 6}
							class="inline-flex items-center gap-1.5 rounded-md bg-emerald-600 px-5 py-2 text-xs font-semibold text-white shadow-lg shadow-emerald-950 hover:bg-emerald-500 disabled:opacity-50 transition cursor-pointer"
						>
							{#if isAddingUser}
								<div class="h-3.5 w-3.5 animate-spin rounded-full border-2 border-white border-t-transparent"></div>
								<span>Creating...</span>
							{:else}
								<UserPlus class="h-3.5 w-3.5" />
								<span>Create User</span>
							{/if}
						</button>
					</div>
				</form>
			</div>
		</div>
	{/if}

	<!-- Admin Reset Password Modal -->
	{#if showResetPwModal && resetTargetUser}
		<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm">
			<div class="w-full max-w-md rounded-lg border border-neutral-800 bg-neutral-900 p-6 shadow-2xl space-y-5 animate-in fade-in zoom-in-95 duration-150">
				<div class="flex items-center justify-between border-b border-neutral-800 pb-4">
					<div class="flex items-center gap-2.5">
						<div class="flex h-9 w-9 items-center justify-center rounded-md bg-purple-950 border border-purple-600/40 text-purple-400">
							<KeyRound class="h-5 w-5" />
						</div>
						<div>
							<h3 class="text-base font-bold text-white">Reset User Password</h3>
							<p class="text-xs text-neutral-400">For account: <strong class="text-neutral-200">{resetTargetUser.username}</strong></p>
						</div>
					</div>
					<button
						type="button"
						onclick={() => (showResetPwModal = false)}
						class="rounded-lg p-1 text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer"
					>
						<X class="h-5 w-5" />
					</button>
				</div>

				{#if resetPwError}
					<div class="rounded-md border border-rose-800/80 bg-rose-950/60 p-3 text-xs text-rose-300 flex items-center gap-2">
						<AlertCircle class="h-4 w-4 shrink-0 text-rose-400" />
						<span>{resetPwError}</span>
					</div>
				{/if}

				{#if resetPwSuccess}
					<div class="rounded-md border border-emerald-600/40 bg-emerald-950/60 p-3 text-xs text-emerald-300 flex items-center gap-2">
						<CheckCircle2 class="h-4 w-4 shrink-0 text-emerald-400" />
						<span>{resetPwSuccess}</span>
					</div>
				{/if}

				<form onsubmit={handleAdminResetPassword} class="space-y-4">
					<div>
						<label for="adminNewPw" class="block text-xs font-semibold text-neutral-300 mb-1">
							New Password * <span class="text-[11px] font-normal text-neutral-500">(minimum 6 characters)</span>
						</label>
						<input
							id="adminNewPw"
							type="password"
							required
							minlength="6"
							bind:value={adminResetNewPw}
							placeholder="Enter new password"
							class="w-full rounded-md border border-neutral-700 bg-neutral-950 px-3.5 py-2 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-purple-500 focus:outline-none focus:ring-1 focus:ring-purple-500"
						/>
					</div>

					<div>
						<label for="adminConfirmPw" class="block text-xs font-semibold text-neutral-300 mb-1">
							Confirm New Password *
						</label>
						<input
							id="adminConfirmPw"
							type="password"
							required
							minlength="6"
							bind:value={adminResetConfirmPw}
							placeholder="Confirm new password"
							class="w-full rounded-md border border-neutral-700 bg-neutral-950 px-3.5 py-2 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-purple-500 focus:outline-none focus:ring-1 focus:ring-purple-500 {adminResetConfirmPw.length > 0 && adminResetNewPw !== adminResetConfirmPw ? 'border-rose-600' : ''}"
						/>
						{#if adminResetConfirmPw.length > 0 && adminResetNewPw !== adminResetConfirmPw}
							<p class="mt-1 text-[11px] text-rose-400">Passwords do not match</p>
						{/if}
					</div>

					<div class="flex items-center justify-end gap-2.5 pt-3 border-t border-neutral-800">
						<button
							type="button"
							onclick={() => (showResetPwModal = false)}
							class="rounded-md px-4 py-2 text-xs font-medium text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer"
						>
							Cancel
						</button>
						<button
							type="submit"
							disabled={isResettingPw || adminResetNewPw.length < 6 || adminResetNewPw !== adminResetConfirmPw}
							class="inline-flex items-center gap-1.5 rounded-md bg-purple-600 px-5 py-2 text-xs font-semibold text-white shadow-lg shadow-purple-950 hover:bg-purple-500 disabled:opacity-50 transition cursor-pointer"
						>
							{#if isResettingPw}
								<div class="h-3.5 w-3.5 animate-spin rounded-full border-2 border-white border-t-transparent"></div>
								<span>Saving...</span>
							{:else}
								<KeyRound class="h-3.5 w-3.5" />
								<span>Reset Password</span>
							{/if}
						</button>
					</div>
				</form>
			</div>
		</div>
	{/if}

	<!-- Create / Edit Custom Role Modal -->
	{#if showRoleModal}
		<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm">
			<div class="w-full max-w-lg max-h-[90vh] flex flex-col rounded-lg border border-neutral-800 bg-neutral-900 shadow-2xl animate-in fade-in zoom-in-95 duration-150">
				<div class="flex items-center justify-between border-b border-neutral-800 p-5 shrink-0">
					<div class="flex items-center gap-2.5">
						<div class="flex h-9 w-9 items-center justify-center rounded-md bg-emerald-950 border border-emerald-600/40 text-emerald-400">
							<Shield class="h-5 w-5" />
						</div>
						<div>
							<h3 class="text-base font-bold text-white">
								{editingRoleId ? `Edit ${editingRoleSystemKey ? 'Default ' : ''}Role` : 'Create Role'}
							</h3>
							<p class="text-[11px] text-neutral-400">Choose exactly which sections &amp; actions this role can access</p>
						</div>
					</div>
					<button
						type="button"
						onclick={() => (showRoleModal = false)}
						class="rounded-lg p-1 text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer"
					>
						<X class="h-5 w-5" />
					</button>
				</div>

				<form onsubmit={handleSaveRole} class="flex flex-col flex-1 min-h-0">
					<div class="p-5 space-y-4 overflow-y-auto flex-1">
						{#if roleModalError}
							<div class="rounded-md border border-rose-800/80 bg-rose-950/60 p-3 text-xs text-rose-300 flex items-center gap-2">
								<AlertCircle class="h-4 w-4 shrink-0 text-rose-400" />
								<span>{roleModalError}</span>
							</div>
						{/if}

						<div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
							<div>
								<label for="roleNameInput" class="block text-xs font-semibold text-neutral-300 mb-1">
									Role Name *
								</label>
								<input
									id="roleNameInput"
									type="text"
									required
									minlength="2"
									maxlength="40"
									disabled={Boolean(editingRoleSystemKey)}
									bind:value={roleName}
									placeholder="e.g. Curator, Lyrics Editor"
									class="w-full rounded-md border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 disabled:opacity-60 disabled:cursor-not-allowed"
								/>
							</div>
							<div>
								<label for="roleDescInput" class="block text-xs font-semibold text-neutral-300 mb-1">
									Description <span class="text-neutral-500 font-normal">(optional)</span>
								</label>
								<input
									id="roleDescInput"
									type="text"
									maxlength="120"
									bind:value={roleDesc}
									placeholder="Short summary of this role"
									class="w-full rounded-md border border-neutral-700 bg-neutral-950 px-3 py-2 text-xs sm:text-sm text-neutral-100 placeholder-neutral-500 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
								/>
							</div>
						</div>

						<div class="space-y-2 pt-1">
							<div class="flex items-center justify-between">
								<span class="text-xs font-semibold text-neutral-300">Permissions</span>
								<span class="text-[11px] text-neutral-500">Player, Stats, Settings &amp; submitting Requests are always included</span>
							</div>
							<div class="space-y-2">
								{#each PERMISSION_DEFS as def (def.key)}
									<div class="p-3 rounded-lg bg-neutral-950/70 border border-neutral-800/80 flex items-center justify-between gap-3">
										<div class="min-w-0">
											<div class="text-xs font-semibold text-neutral-100">{def.label}</div>
											<div class="text-[11px] text-neutral-500 leading-snug">{def.description}</div>
										</div>
										<label class="relative inline-flex items-center cursor-pointer shrink-0">
											<input
												type="checkbox"
												bind:checked={rolePerms[def.key]}
												class="sr-only peer"
											/>
											<div class="w-10 h-5 bg-neutral-800 border border-neutral-700 rounded-full peer peer-checked:bg-emerald-500 peer-checked:border-emerald-400 relative transition-colors after:content-[''] after:absolute after:top-0.5 after:left-0.5 after:w-4 after:h-4 after:bg-white after:rounded-full after:transition-all peer-checked:after:translate-x-5"></div>
										</label>
									</div>
								{/each}
							</div>
						</div>
					</div>

					<div class="flex items-center justify-end gap-2.5 p-5 border-t border-neutral-800 shrink-0">
						<button
							type="button"
							onclick={() => (showRoleModal = false)}
							class="rounded-md px-4 py-2 text-xs font-medium text-neutral-400 hover:text-white hover:bg-neutral-800 transition cursor-pointer"
						>
							Cancel
						</button>
						<button
							type="submit"
							disabled={isSavingRole || roleName.trim().length < 2}
							class="inline-flex items-center gap-1.5 rounded-md bg-emerald-600 px-5 py-2 text-xs font-semibold text-white shadow-lg shadow-emerald-950 hover:bg-emerald-500 disabled:opacity-50 transition cursor-pointer"
						>
							{#if isSavingRole}
								<div class="h-3.5 w-3.5 animate-spin rounded-full border-2 border-white border-t-transparent"></div>
								<span>Saving...</span>
							{:else}
								<Shield class="h-3.5 w-3.5" />
								<span>{editingRoleId ? 'Save Changes' : 'Create Role'}</span>
							{/if}
						</button>
					</div>
				</form>
			</div>
		</div>
	{/if}
</div>
