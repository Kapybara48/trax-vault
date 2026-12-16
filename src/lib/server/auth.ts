import crypto from 'node:crypto';
import { db, getCustomRoleById, getRoleBySystemKey } from '$lib/server/db.js';
import { persistUserSubsonicSecret } from './subsonic/crypto.js';
import { ALL_PERMISSIONS, EMPTY_PERMISSIONS, type RolePermissions } from '$lib/permissions.js';

export interface User {
	id: number;
	username: string;
	role: string;
	is_owner?: number;
	custom_role_id?: number | null;
	custom_role_name?: string | null;
	created_at?: string;
}

export function getEffectivePermissions(user: User | null, authDisabled = false): RolePermissions {
	if (authDisabled) return { ...ALL_PERMISSIONS };
	if (!user) return { ...EMPTY_PERMISSIONS };
	if (user.is_owner === 1) {
		return { ...ALL_PERMISSIONS };
	}
	if (user.role === 'admin') {
		const adminRole = getRoleBySystemKey('admin');
		return adminRole ? { ...adminRole.permissions } : { ...ALL_PERMISSIONS };
	}
	if (user.custom_role_id) {
		const role = getCustomRoleById(user.custom_role_id);
		if (role) return { ...role.permissions };
	}
	const userRole = getRoleBySystemKey('user');
	return userRole ? { ...userRole.permissions } : { ...EMPTY_PERMISSIONS };
}

export const SESSION_COOKIE_NAME = 'vault_session';

let authDisabledWarned = false;

export function isAuthDisabled(): boolean {
	const val = process.env.AUTH_DISABLED || process.env.DISABLE_AUTH;
	const disabled = val === 'true' || val === '1';
	if (disabled) {
		if (process.env.NODE_ENV === 'production' && process.env.ALLOW_INSECURE_AUTH_BYPASS !== 'true') {
			console.error(
				'🚨 CRITICAL SECURITY ERROR: Authentication bypass (AUTH_DISABLED=true) is blocked in production mode. Set ALLOW_INSECURE_AUTH_BYPASS=true if this instance is running on an isolated, strictly private network.'
			);
			return false;
		}
		if (!authDisabledWarned) {
			authDisabledWarned = true;
			console.warn(
				'⚠️  SECURITY WARNING: Authentication is globally disabled (AUTH_DISABLED=true). All requests are granted administrator privileges.'
			);
		}
	}
	return disabled;
}

/**
 * Determine whether session cookies should be marked secure
 */
export function isCookieSecure(url?: URL): boolean {
	if (process.env.COOKIE_SECURE !== undefined) {
		return process.env.COOKIE_SECURE === 'true' || process.env.COOKIE_SECURE === '1';
	}
	if (url?.protocol === 'https:') {
		return true;
	}
	return process.env.NODE_ENV === 'production';
}

/**
 * Centralized session cookie configuration
 */
export function getSessionCookieOptions(url?: URL): {
	path: string;
	httpOnly: boolean;
	sameSite: 'lax';
	secure: boolean;
	maxAge: number;
} {
	return {
		path: '/',
		httpOnly: true,
		sameSite: 'lax',
		secure: isCookieSecure(url),
		maxAge: 30 * 24 * 60 * 60 // 30 days
	};
}

/**
 * Hash password using Node's built-in scrypt
 */
export function hashPassword(password: string): { hash: string; salt: string } {
	const salt = crypto.randomBytes(16).toString('hex');
	const hash = crypto.scryptSync(password, salt, 64).toString('hex');
	return { hash, salt };
}

/**
 * Verify password against stored hash and salt defensively
 */
export function verifyPassword(password: string, storedHash: string, salt: string): boolean {
	if (!password || !storedHash || !salt) {
		return false;
	}
	try {
		const hash = crypto.scryptSync(password, salt, 64).toString('hex');
		const hashBuf = Buffer.from(hash, 'hex');
		const storedBuf = Buffer.from(storedHash, 'hex');

		if (hashBuf.length !== storedBuf.length) {
			return false;
		}

		return crypto.timingSafeEqual(hashBuf, storedBuf);
	} catch {
		return false;
	}
}

/**
 * Check if at least one user exists in the SQLite database
 */
export function hasAnyUser(): boolean {
	if (isAuthDisabled()) return true;
	try {
		const row = db.prepare('SELECT COUNT(*) as count FROM users').get() as { count: number };
		return (row?.count || 0) > 0;
	} catch {
		return false;
	}
}

/**
 * Create initial admin user on first run
 */
export function createInitialAdmin(username: string, password: string): User {
	const trimmedUser = username.trim().toLowerCase();
	const { hash, salt } = hashPassword(password);

	const result = db.prepare(`
		INSERT INTO users (username, password_hash, salt, role, is_owner)
		VALUES (?, ?, ?, 'admin', 1)
	`).run(trimmedUser, hash, salt);

	const user: User = {
		id: Number(result.lastInsertRowid),
		username: trimmedUser,
		role: 'admin',
		is_owner: 1,
		custom_role_id: null
	};

	try {
		persistUserSubsonicSecret(user.id, password);
	} catch (e) {
		console.error('Failed to auto-persist Subsonic secret for admin:', e);
	}

	return user;
}

/**
 * Authenticate user with username and password
 */
export function authenticateUser(username: string, password: string): User | null {
	const trimmedUser = username.trim().toLowerCase();
	const row = db.prepare(
		'SELECT id, username, password_hash, salt, role, subsonic_secret FROM users WHERE username = ?'
	).get(trimmedUser) as any;

	if (!row) {
		return null;
	}

	const isValid = verifyPassword(password, row.password_hash, row.salt);
	if (!isValid) {
		return null;
	}

	// Auto sync subsonic secret on successful login
	try {
		persistUserSubsonicSecret(row.id, password);
	} catch (e) {
		console.error('Failed to auto-persist Subsonic secret on login:', e);
	}

	return {
		id: row.id,
		username: row.username,
		role: row.role
	};
}

/**
 * Create a new session for a user (valid for 30 days)
 */
export function createSession(userId: number): string {
	const sessionId = crypto.randomBytes(32).toString('hex');
	const expiresAt = new Date(Date.now() + 30 * 24 * 60 * 60 * 1000).toISOString();

	db.prepare('INSERT INTO sessions (id, user_id, expires_at) VALUES (?, ?, ?)').run(
		sessionId,
		userId,
		expiresAt
	);

	return sessionId;
}

/**
 * Validate session token and return user if valid
 */
export function validateSession(sessionId: string): User | null {
	if (!sessionId) return null;

	const now = new Date().toISOString();
	const row = db.prepare(`
		SELECT u.id, u.username, u.role, u.is_owner, u.custom_role_id, r.name as custom_role_name, s.expires_at
		FROM sessions s
		JOIN users u ON u.id = s.user_id
		LEFT JOIN custom_roles r ON r.id = u.custom_role_id
		WHERE s.id = ? AND s.expires_at > ?
	`).get(sessionId, now) as any;

	if (!row) {
		return null;
	}

	return {
		id: row.id,
		username: row.username,
		role: row.role,
		is_owner: row.is_owner ? 1 : 0,
		custom_role_id: row.custom_role_id ?? null,
		custom_role_name: row.custom_role_name ?? null
	};
}

/**
 * Invalidate a session (logout)
 */
export function deleteSession(sessionId: string): void {
	if (!sessionId) return;
	db.prepare('DELETE FROM sessions WHERE id = ?').run(sessionId);
}

/**
 * Retrieve user by ID
 */
export function getUserById(id: number): User | null {
	const row = db
		.prepare(`
			SELECT u.id, u.username, u.role, u.is_owner, u.custom_role_id, r.name as custom_role_name, u.created_at
			FROM users u
			LEFT JOIN custom_roles r ON r.id = u.custom_role_id
			WHERE u.id = ?
		`)
		.get(id) as any;
	if (!row) return null;
	return {
		id: row.id,
		username: row.username,
		role: row.role,
		is_owner: row.is_owner ? 1 : 0,
		custom_role_id: row.custom_role_id ?? null,
		custom_role_name: row.custom_role_name ?? null,
		created_at: row.created_at
	};
}

/**
 * Change password for a user after validating their current password
 */
export function changePassword(
	userId: number,
	currentPassword: string,
	newPassword: string
): { success: boolean; error?: string } {
	if (!newPassword || newPassword.length < 6) {
		return { success: false, error: 'New password must be at least 6 characters long' };
	}

	const row = db.prepare(
		'SELECT id, username, password_hash, salt FROM users WHERE id = ?'
	).get(userId) as { id: number; username: string; password_hash: string; salt: string } | undefined;

	if (!row) {
		return { success: false, error: 'User account not found' };
	}

	const isValid = verifyPassword(currentPassword, row.password_hash, row.salt);
	if (!isValid) {
		return { success: false, error: 'Current password is incorrect' };
	}

	const { hash, salt } = hashPassword(newPassword);
	db.prepare(
		"UPDATE users SET password_hash = ?, salt = ?, updated_at = datetime('now') WHERE id = ?"
	).run(hash, salt, userId);

	try {
		persistUserSubsonicSecret(userId, newPassword);
	} catch (e) {
		console.error('Failed to update Subsonic secret on password change:', e);
	}

	return { success: true };
}

/**
 * Check if public registration is disabled via environment variables.
 * Defaults to false (public registration enabled).
 * Can be disabled by setting DISABLE_REGISTRATION=true or DISABLE_ACCOUNT_CREATION=true.
 */
export function isRegistrationDisabled(): boolean {
	const disableEnv = process.env.DISABLE_REGISTRATION ?? process.env.DISABLE_ACCOUNT_CREATION;
	if (disableEnv !== undefined) {
		return disableEnv === 'true' || disableEnv === '1';
	}
	return false;
}

/**
 * Create a new user account with role validation and Subsonic secret synchronization
 */
export function createUser(
	username: string,
	password: string,
	role: 'user' | 'admin' = 'user',
	customRoleId: number | null = null
): { user?: User; error?: string } {
	const trimmedUser = username.trim().toLowerCase();
	if (!trimmedUser || trimmedUser.length < 3 || trimmedUser.length > 32) {
		return { error: 'Username must be between 3 and 32 characters' };
	}
	if (!/^[a-z0-9_.-]+$/.test(trimmedUser)) {
		return { error: 'Username can only contain letters, numbers, hyphens, periods, and underscores' };
	}
	if (!password || password.length < 6) {
		return { error: 'Password must be at least 6 characters long' };
	}

	const existing = db.prepare('SELECT id FROM users WHERE username = ?').get(trimmedUser);
	if (existing) {
		return { error: 'Username already taken' };
	}

	const effectiveCustomRoleId = role === 'admin' ? null : customRoleId;
	if (effectiveCustomRoleId !== null && !getCustomRoleById(effectiveCustomRoleId)) {
		return { error: 'Selected custom role does not exist' };
	}

	const { hash, salt } = hashPassword(password);
	const result = db.prepare(`
		INSERT INTO users (username, password_hash, salt, role, is_owner, custom_role_id)
		VALUES (?, ?, ?, ?, 0, ?)
	`).run(trimmedUser, hash, salt, role, effectiveCustomRoleId);

	const user: User = {
		id: Number(result.lastInsertRowid),
		username: trimmedUser,
		role,
		is_owner: 0,
		custom_role_id: effectiveCustomRoleId
	};

	try {
		persistUserSubsonicSecret(user.id, password);
	} catch (e) {
		console.error('Failed to auto-persist Subsonic secret for user:', e);
	}

	return { user };
}

/**
 * Retrieve all users with statistics (playlists, starred items) for admin management
 */
export function getAllUsers(): Array<User & { created_at: string; playlist_count: number; starred_count: number }> {
	try {
		return db.prepare(`
			SELECT u.id, u.username, u.role, u.is_owner, u.custom_role_id, r.name as custom_role_name, u.created_at,
				(SELECT COUNT(*) FROM playlists p WHERE p.user_id = u.id) as playlist_count,
				(SELECT COUNT(*) FROM starred_items s WHERE s.user_id = u.id) as starred_count
			FROM users u
			LEFT JOIN custom_roles r ON r.id = u.custom_role_id
			ORDER BY u.is_owner DESC, u.id ASC
		`).all() as any[];
	} catch (err) {
		console.error('Failed to query all users:', err);
		return [];
	}
}

/**
 * Delete a user account (owner protected)
 */
export function deleteUser(
	targetUserId: number,
	requestingUserId: number,
	requestingIsOwner = false
): { success: boolean; error?: string } {
	if (targetUserId === requestingUserId) {
		return { success: false, error: 'You cannot delete your own account' };
	}

	const targetUser = db
		.prepare('SELECT id, username, role, is_owner FROM users WHERE id = ?')
		.get(targetUserId) as { id: number; username: string; role: string; is_owner: number } | undefined;
	if (!targetUser) {
		return { success: false, error: 'User not found' };
	}

	if (targetUser.is_owner === 1) {
		return { success: false, error: 'The Server Owner account cannot be deleted' };
	}

	if (targetUser.role === 'admin' && !requestingIsOwner) {
		return { success: false, error: 'Only the Server Owner can delete administrator accounts' };
	}

	db.prepare('DELETE FROM users WHERE id = ?').run(targetUserId);
	return { success: true };
}

/**
 * Update a user's built-in role or custom role (owner protected)
 */
export function updateUserRole(
	targetUserId: number,
	newRole: 'admin' | 'user',
	requestingUserId: number,
	customRoleId: number | null = null,
	requestingIsOwner = false
): { success: boolean; error?: string } {
	const targetUser = db
		.prepare('SELECT id, role, is_owner FROM users WHERE id = ?')
		.get(targetUserId) as { id: number; role: string; is_owner: number } | undefined;
	if (!targetUser) {
		return { success: false, error: 'User not found' };
	}

	if (targetUser.is_owner === 1) {
		return { success: false, error: 'The Server Owner account cannot be demoted or changed' };
	}

	if (targetUserId === requestingUserId && newRole !== 'admin') {
		return { success: false, error: 'You cannot demote your own account' };
	}

	if ((targetUser.role === 'admin' || newRole === 'admin') && !requestingIsOwner) {
		return { success: false, error: 'Only the Server Owner can grant or revoke full Admin role' };
	}

	const effectiveCustomRoleId = newRole === 'admin' ? null : customRoleId;
	if (effectiveCustomRoleId !== null && !getCustomRoleById(effectiveCustomRoleId)) {
		return { success: false, error: 'Selected custom role does not exist' };
	}

	db.prepare(
		"UPDATE users SET role = ?, custom_role_id = ?, updated_at = datetime('now') WHERE id = ?"
	).run(newRole, effectiveCustomRoleId, targetUserId);
	return { success: true };
}

/**
 * Reset password for a target user (owner protected)
 */
export function adminResetPassword(
	targetUserId: number,
	newPassword: string,
	requestingIsOwner = false
): { success: boolean; error?: string } {
	if (!newPassword || newPassword.length < 6) {
		return { success: false, error: 'Password must be at least 6 characters long' };
	}

	const user = db
		.prepare('SELECT id, role, is_owner FROM users WHERE id = ?')
		.get(targetUserId) as { id: number; role: string; is_owner: number } | undefined;
	if (!user) {
		return { success: false, error: 'User not found' };
	}

	if (user.is_owner === 1) {
		return { success: false, error: 'The Server Owner password cannot be reset by another user' };
	}

	if (user.role === 'admin' && !requestingIsOwner) {
		return { success: false, error: 'Only the Server Owner can reset an administrator password' };
	}

	const { hash, salt } = hashPassword(newPassword);
	db.prepare("UPDATE users SET password_hash = ?, salt = ?, updated_at = datetime('now') WHERE id = ?").run(hash, salt, targetUserId);

	try {
		persistUserSubsonicSecret(targetUserId, newPassword);
	} catch (e) {
		console.error('Failed to update Subsonic secret on admin password reset:', e);
	}

	// Invalidate existing sessions for this user so they must log in with new password
	db.prepare('DELETE FROM sessions WHERE user_id = ?').run(targetUserId);

	return { success: true };
}
