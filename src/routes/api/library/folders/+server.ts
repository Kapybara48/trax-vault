import fs from 'node:fs';
import path from 'node:path';
import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types.js';
import { AUDIO_EXTENSIONS, getMusicDirectory, isPathWithin } from '$lib/server/scanner.js';

function sanitizeFolderName(name: string): string {
	return (name || '')
		.replace(/[/\\?%*:|"<>]/g, '_')
		.replace(/\.+$/g, '')
		.replace(/\s+/g, ' ')
		.trim();
}

function resolveCanonicalMusicDir(): string {
	const musicDir = getMusicDirectory();
	if (!fs.existsSync(musicDir)) {
		fs.mkdirSync(musicDir, { recursive: true });
	}
	return fs.realpathSync(musicDir);
}

function resolveSafeSubdir(canonicalMusicDir: string, relPath: string): string | null {
	const cleaned = (relPath || '').replace(/\\/g, '/').replace(/^\/+/, '').trim();
	const target = cleaned ? path.resolve(canonicalMusicDir, cleaned) : canonicalMusicDir;
	if (target !== canonicalMusicDir && !isPathWithin(target, canonicalMusicDir)) {
		return null;
	}
	return target;
}

function searchFoldersRecursive(
	canonicalMusicDir: string,
	query: string,
	maxDepth = 5,
	maxResults = 100
): Array<{ name: string; path: string }> {
	const tokens = query
		.toLowerCase()
		.split(/\s+/)
		.map((t) => t.trim())
		.filter(Boolean);
	if (tokens.length === 0) return [];

	const matches: Array<{ name: string; path: string; score: number }> = [];

	function walk(dir: string, depth: number) {
		if (depth > maxDepth || matches.length >= maxResults * 3) return;
		let entries: fs.Dirent[];
		try {
			entries = fs.readdirSync(dir, { withFileTypes: true });
		} catch {
			return;
		}
		for (const entry of entries) {
			if (entry.name.startsWith('.') || !entry.isDirectory()) continue;
			const childAbs = path.join(dir, entry.name);
			const childRel = path.relative(canonicalMusicDir, childAbs).replace(/\\/g, '/');
			const relLower = childRel.toLowerCase();
			const nameLower = entry.name.toLowerCase();

			if (tokens.every((tok) => relLower.includes(tok))) {
				let score = 0;
				if (nameLower === tokens.join(' ')) score += 100;
				else if (nameLower.startsWith(tokens[0])) score += 50;
				else if (tokens.every((tok) => nameLower.includes(tok))) score += 30;
				// Prefer shallower paths slightly when equally matched
				score -= depth * 2;
				matches.push({ name: entry.name, path: childRel, score });
			}
			walk(childAbs, depth + 1);
		}
	}

	walk(canonicalMusicDir, 1);

	matches.sort((a, b) => {
		if (b.score !== a.score) return b.score - a.score;
		return a.path.localeCompare(b.path, undefined, { sensitivity: 'base', numeric: true });
	});

	return matches.slice(0, maxResults).map(({ name, path: p }) => ({ name, path: p }));
}

export const GET: RequestHandler = async ({ url, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	if (!locals.permissions?.manage_uploads && !locals.permissions?.view_vault) {
		return json({ error: 'Uploads permission required' }, { status: 403 });
	}

	try {
		const canonicalMusicDir = resolveCanonicalMusicDir();
		const searchParam = (url.searchParams.get('search') || '').trim();
		if (searchParam) {
			const folders = searchFoldersRecursive(canonicalMusicDir, searchParam);
			return json({ search: searchParam, folders });
		}

		const relParam = url.searchParams.get('path') || '';
		const targetDir = resolveSafeSubdir(canonicalMusicDir, relParam);

		if (!targetDir || !fs.existsSync(targetDir)) {
			return json({ error: 'Folder not found' }, { status: 404 });
		}

		const entries = fs.readdirSync(targetDir, { withFileTypes: true });
		const folders: Array<{ name: string; path: string }> = [];
		let audioCount = 0;

		for (const entry of entries) {
			if (entry.name.startsWith('.')) continue;
			if (entry.isDirectory()) {
				const childAbs = path.join(targetDir, entry.name);
				const childRel = path.relative(canonicalMusicDir, childAbs).replace(/\\/g, '/');
				folders.push({ name: entry.name, path: childRel });
			} else if (entry.isFile()) {
				const ext = path.extname(entry.name).toLowerCase();
				if (AUDIO_EXTENSIONS.has(ext)) audioCount++;
			}
		}

		folders.sort((a, b) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base', numeric: true }));

		const currentRel =
			targetDir === canonicalMusicDir
				? ''
				: path.relative(canonicalMusicDir, targetDir).replace(/\\/g, '/');

		const parentRel =
			currentRel === ''
				? null
				: currentRel.includes('/')
					? currentRel.slice(0, currentRel.lastIndexOf('/'))
					: '';

		return json({
			currentPath: currentRel,
			parentPath: parentRel,
			folders,
			audioCount
		});
	} catch (err: any) {
		console.error('[LibraryFolders] GET failed:', err);
		return json({ error: err?.message || 'Failed to read folders' }, { status: 500 });
	}
};

export const POST: RequestHandler = async ({ request, locals }) => {
	const user = locals.user;
	if (!user) return json({ error: 'Unauthorized' }, { status: 401 });
	if (!locals.permissions?.manage_uploads && !locals.permissions?.view_vault) {
		return json({ error: 'Uploads permission required' }, { status: 403 });
	}

	try {
		const body = await request.json();
		const parentPath = String(body?.parentPath || '');
		const rawName = String(body?.name || '');
		const cleanName = sanitizeFolderName(rawName);

		if (!cleanName || cleanName === '.' || cleanName === '..') {
			return json({ error: 'Please enter a valid folder name.' }, { status: 400 });
		}

		const canonicalMusicDir = resolveCanonicalMusicDir();
		const parentAbs = resolveSafeSubdir(canonicalMusicDir, parentPath);
		if (!parentAbs || !fs.existsSync(parentAbs)) {
			return json({ error: 'Parent folder not found' }, { status: 404 });
		}

		const newDirAbs = path.resolve(parentAbs, cleanName);
		if (!isPathWithin(newDirAbs, canonicalMusicDir)) {
			return json({ error: 'Invalid folder path' }, { status: 403 });
		}

		fs.mkdirSync(newDirAbs, { recursive: true });
		const createdPath = path.relative(canonicalMusicDir, newDirAbs).replace(/\\/g, '/');

		return json({ success: true, name: cleanName, path: createdPath });
	} catch (err: any) {
		console.error('[LibraryFolders] POST failed:', err);
		return json({ error: err?.message || 'Failed to create folder' }, { status: 500 });
	}
};
