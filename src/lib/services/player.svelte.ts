import type { Track, Album } from '$lib/types/index.js';
import { offlineStorage } from '$lib/services/offline.svelte.js';

export interface PlayerAlbum extends Album {
	tracks: Track[];
}

export type RepeatMode = 'off' | 'all' | 'one';

export interface SyncRoomSummary {
	id: string;
	type: 'personal' | 'shared';
	code: string | null;
	name: string;
	hostUserId: number;
	hostUsername: string;
	isPublic: boolean;
	allowGuestControl: boolean;
	listenerCount: number;
	currentTrackTitle: string | null;
	currentTrackArtist: string | null;
	currentCoverUrl: string | null;
	isPlaying: boolean;
}

export interface SyncDeviceInfo {
	deviceId: string;
	deviceName: string;
	userId: number;
	username: string;
	isAudioOutput: boolean;
	isStandalone: boolean;
	volume?: number;
	standaloneTrackTitle?: string | null;
	standaloneTrackArtist: string | null;
	standaloneIsPlaying: boolean;
	connectedAtMs: number;
	lastSeenMs: number;
}

export interface SyncPlaybackState {
	currentTrack: Track | null;
	currentAlbum: { id?: number; title: string; artist: string; cover_url: string | null } | null;
	activeQueue: Track[];
	queueIndex: number;
	userQueueCount?: number;
	isPlaying: boolean;
	positionSec: number;
	durationSec: number;
	shuffleEnabled: boolean;
	repeatMode: RepeatMode;
	updatedAtServerMs: number;
	updatedByDeviceId: string | null;
	updatedByUsername: string | null;
}

function detectFriendlyDeviceName(): string {
	if (typeof navigator === 'undefined') return 'Web Browser';
	const ua = navigator.userAgent || '';

	let os = 'Desktop';
	if (/Android/i.test(ua)) os = 'Android';
	else if (/iPad/i.test(ua)) os = 'iPad';
	else if (/iPhone|iPod/i.test(ua)) os = 'iPhone';
	else if (/Mac OS X|Macintosh/i.test(ua)) os = 'macOS';
	else if (/Windows/i.test(ua)) os = 'Windows PC';
	else if (/Linux/i.test(ua)) os = 'Linux PC';

	let browser = 'Browser';
	if (/Edg\//i.test(ua)) browser = 'Edge';
	else if (/OPR\/|Opera/i.test(ua)) browser = 'Opera';
	else if (/Firefox\//i.test(ua)) browser = 'Firefox';
	else if (/Chrome\//i.test(ua)) browser = 'Chrome';
	else if (/Safari\//i.test(ua)) browser = 'Safari';

	return `${os} (${browser})`;
}

class GlobalPlayer {
	currentTrack = $state<Track | null>(null);
	currentAlbum = $state<PlayerAlbum | null>(null);
	activeQueue = $state<Track[]>([]);
	queueIndex = $state<number>(-1);
	userQueueCount = $state<number>(0);
	isPlaying = $state<boolean>(false);
	currentTime = $state<number>(0);
	duration = $state<number>(0);
	volume = $state<number>(0.8);
	isMuted = $state<boolean>(false);
	shuffleEnabled = $state<boolean>(false);
	repeatMode = $state<RepeatMode>('off');

	// Multi-Device Sync & "Listen Together" Reactive State
	deviceId = $state<string>('');
	deviceName = $state<string>('Web Player');
	syncConnected = $state<boolean>(false);
	standaloneMode = $state<boolean>(true);
	localAudioEnabled = $state<boolean>(true);
	audioUnlockRequired = $state<boolean>(false);
	activeRoom = $state<SyncRoomSummary | null>(null);
	connectedDevices = $state<SyncDeviceInfo[]>([]);
	publicRooms = $state<SyncRoomSummary[]>([]);
	showSyncModal = $state<boolean>(false);
	syncModalTab = $state<'devices' | 'rooms'>('devices');
	lastSyncUpdatedBy = $state<string | null>(null);

	// Streaming & Transcoding Quality Settings ('original' | '320' | '192' | '128')
	streamingQuality = $state<'original' | '320' | '192' | '128'>('original');
	isCurrentTrackOffline = $state<boolean>(false);

	private audioEl: HTMLAudioElement | null = null;
	private lastSavedSessionTime = 0;
	private lastNativePlaybackUpdateTime = 0;

	// Listening statistics delta tracker (only counts active local audio playback)
	private statsTrackId: number | null = null;
	private statsTrackDurationMs = 0;
	private statsPendingMs = 0;
	private statsSessionTotalMs = 0;
	private statsPlayCounted = false;
	private statsCompletedCounted = false;
	private statsLastTickMs = 0;
	private statsUnloadBound = false;

	private resetListeningSession(track: Track | null) {
		this.statsTrackId = track ? track.id : null;
		this.statsTrackDurationMs = track?.duration_ms && track.duration_ms > 0 ? track.duration_ms : 0;
		this.statsPendingMs = 0;
		this.statsSessionTotalMs = 0;
		this.statsPlayCounted = false;
		this.statsCompletedCounted = false;
		this.statsLastTickMs = Date.now();
	}

	private tickListeningStats() {
		if (!this.isPlaying || !this.localAudioEnabled || !this.currentTrack) {
			this.statsLastTickMs = 0;
			return;
		}
		const now = Date.now();
		if (this.statsTrackId !== this.currentTrack.id) {
			this.flushListeningStats(true, false);
			this.resetListeningSession(this.currentTrack);
			return;
		}
		if (this.statsTrackDurationMs <= 0 && this.duration > 0) {
			this.statsTrackDurationMs = Math.round(this.duration * 1000);
		}
		if (this.statsLastTickMs > 0) {
			const delta = now - this.statsLastTickMs;
			if (delta > 0 && delta <= 2000) {
				this.statsPendingMs += delta;
				this.statsSessionTotalMs += delta;
			}
		}
		this.statsLastTickMs = now;

		if (this.statsPendingMs >= 30000) {
			this.flushListeningStats(false, false);
		}
	}

	private flushListeningStats(isEndingTrack: boolean, useBeacon: boolean) {
		if (!this.statsTrackId) return;
		const trackId = this.statsTrackId;
		const pendingMs = Math.round(this.statsPendingMs);
		const durMs = this.statsTrackDurationMs || (this.duration > 0 ? Math.round(this.duration * 1000) : 0);

		const playThresholdMs = durMs > 0 ? Math.min(30000, durMs * 0.5) : 30000;
		const completeThresholdMs = durMs > 0 ? durMs * 0.8 : 120000;

		let countedPlay = false;
		if (!this.statsPlayCounted && this.statsSessionTotalMs >= playThresholdMs) {
			countedPlay = true;
			this.statsPlayCounted = true;
		}

		let completed = false;
		if (!this.statsCompletedCounted && this.statsSessionTotalMs >= completeThresholdMs) {
			completed = true;
			this.statsCompletedCounted = true;
		}

		const skipped =
			isEndingTrack &&
			!this.statsPlayCounted &&
			this.statsSessionTotalMs >= 1000 &&
			this.statsSessionTotalMs < 30000;

		if (pendingMs >= 1000 || countedPlay || completed || skipped) {
			this.statsPendingMs = 0;
			const payload = JSON.stringify({
				trackId,
				listenedMs: pendingMs,
				countedPlay,
				completed,
				skipped,
				source: 'web'
			});

			if (useBeacon && typeof navigator !== 'undefined' && typeof navigator.sendBeacon === 'function') {
				try {
					navigator.sendBeacon('/api/stats/listening', new Blob([payload], { type: 'application/json' }));
				} catch {}
			} else if (typeof fetch !== 'undefined') {
				fetch('/api/stats/listening', {
					method: 'POST',
					headers: { 'Content-Type': 'application/json' },
					body: payload,
					keepalive: useBeacon
				}).catch(() => {});
			}
		}

		if (isEndingTrack) {
			this.statsTrackId = null;
			this.statsPendingMs = 0;
			this.statsSessionTotalMs = 0;
			this.statsPlayCounted = false;
			this.statsCompletedCounted = false;
			this.statsLastTickMs = 0;
		}
	}

	private persistSessionSnapshot() {
		if (typeof localStorage === 'undefined' || !this.currentTrack) return;
		try {
			const snapshot = {
				track: this.currentTrack,
				album: this.currentAlbum,
				queue: this.activeQueue,
				queueIndex: this.queueIndex,
				userQueueCount: this.userQueueCount,
				currentTime: Math.round(this.currentTime * 10) / 10,
				duration: this.duration,
				savedAt: Date.now()
			};
			localStorage.setItem('traxvault_last_session', JSON.stringify(snapshot));
		} catch {}
	}
	private historyTrackIds: number[] = [];
	private initialized = false;
	private eventSource: EventSource | null = null;
	private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
	private serverClockOffsetMs = 0;
	private remoteRefPositionSec = 0;
	private remoteRefServerMs = 0;
	private isApplyingRemoteState = false;
	private isLoadingAudioSrc = false;
	private activeLoadSeq: number | null = null;
	private suppressPauseUntilMs = 0;
	private audioLoadSeq = 0;
	private loadedAudioTrackId: number | null = null;
	private endedAdvanceFallbackTimer: ReturnType<typeof setTimeout> | null = null;
	private audioRetryTimer: ReturnType<typeof setTimeout> | null = null;
	private audioRetryCount = 0;
	private audioRetrySeq = -1;

	private clearEndedAdvanceFallback() {
		if (this.endedAdvanceFallbackTimer) {
			clearTimeout(this.endedAdvanceFallbackTimer);
			this.endedAdvanceFallbackTimer = null;
		}
	}

	private clearAudioRetry() {
		if (this.audioRetryTimer) {
			clearTimeout(this.audioRetryTimer);
			this.audioRetryTimer = null;
		}
	}

	private isRoomAdvanceLeader(): boolean {
		if (!this.activeRoom || this.activeRoom.type !== 'shared' || this.standaloneMode) return true;
		const syncedAudio = this.connectedDevices.filter((d) => !d.isStandalone && d.isAudioOutput);
		if (syncedAudio.length <= 1) return true;
		const hostAudio = syncedAudio.find((d) => d.userId === this.activeRoom!.hostUserId);
		if (hostAudio) return hostAudio.deviceId === this.deviceId;
		return syncedAudio[0].deviceId === this.deviceId;
	}

	init(el: HTMLAudioElement) {
		if (this.audioEl === el) return;
		this.audioEl = el;

		if (!this.initialized) {
			this.initialized = true;

			// Restore or generate persistent Device ID & Friendly Name
			try {
				let savedDeviceId = localStorage.getItem('traxvault_device_id');
				if (!savedDeviceId) {
					savedDeviceId =
						typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
							? crypto.randomUUID()
							: 'dev_' + Math.random().toString(36).slice(2) + Date.now().toString(36);
					localStorage.setItem('traxvault_device_id', savedDeviceId);
				}
				this.deviceId = savedDeviceId;

				const savedDeviceName = localStorage.getItem('traxvault_device_name');
				if (savedDeviceName && savedDeviceName.trim()) {
					this.deviceName = savedDeviceName.trim();
				} else {
					this.deviceName = detectFriendlyDeviceName();
					localStorage.setItem('traxvault_device_name', this.deviceName);
				}

				const savedStandalone = localStorage.getItem('traxvault_standalone_mode');
				if (savedStandalone === 'false') {
					this.standaloneMode = false;
				} else {
					this.standaloneMode = true;
					this.localAudioEnabled = true;
				}
			} catch {
				this.deviceId = 'dev_' + Math.random().toString(36).slice(2);
				this.deviceName = detectFriendlyDeviceName();
			}

			// Restore saved volume
			try {
				const saved =
					localStorage.getItem('traxvault_player_volume') ||
					localStorage.getItem('trackvault_player_volume');
				if (saved) {
					this.volume = parseFloat(saved);
				}
			} catch {}

			// Restore saved shuffle and repeat modes
			try {
				const savedShuffle =
					localStorage.getItem('traxvault_player_shuffle') ??
					localStorage.getItem('trackvault_player_shuffle');
				if (savedShuffle !== null) {
					this.shuffleEnabled = savedShuffle === 'true';
				}
				const savedRepeat =
					localStorage.getItem('traxvault_player_repeat') ||
					localStorage.getItem('trackvault_player_repeat');
				if (savedRepeat === 'off' || savedRepeat === 'all' || savedRepeat === 'one') {
					this.repeatMode = savedRepeat;
				}
			} catch {}

			// Restore streaming quality
			try {
				const savedQuality = localStorage.getItem('traxvault_streaming_quality');
				if (
					savedQuality === 'original' ||
					savedQuality === '320' ||
					savedQuality === '192' ||
					savedQuality === '128'
				) {
					this.streamingQuality = savedQuality;
				}
			} catch {}

			// Restore last played track and exact playback position from localStorage
			try {
				const savedSessionStr = localStorage.getItem('traxvault_last_session');
				if (savedSessionStr) {
					const savedSession = JSON.parse(savedSessionStr);
					if (savedSession && savedSession.track) {
						this.currentTrack = savedSession.track;
						if (savedSession.album) {
							this.currentAlbum = savedSession.album;
						}
						if (Array.isArray(savedSession.queue) && savedSession.queue.length > 0) {
							this.activeQueue = savedSession.queue;
						} else {
							this.activeQueue = [savedSession.track];
						}
						if (typeof savedSession.queueIndex === 'number') {
							this.queueIndex = savedSession.queueIndex;
						}
						if (typeof savedSession.userQueueCount === 'number') {
							this.userQueueCount = Math.max(0, savedSession.userQueueCount);
						}
						const savedTime = typeof savedSession.currentTime === 'number' ? Math.max(0, savedSession.currentTime) : 0;
						this.currentTime = savedTime;
						this.remoteRefPositionSec = savedTime;
						this.remoteRefServerMs = Date.now();
						if (typeof savedSession.duration === 'number' && savedSession.duration > 0) {
							this.duration = savedSession.duration;
						} else if (savedSession.track.duration_ms) {
							this.duration = savedSession.track.duration_ms / 1000;
						}

						// Prepare audio element with the exact track and seek position (without auto-playing)
						this.loadedAudioTrackId = savedSession.track.id;
						el.src = this.getAudioUrl(savedSession.track.id);
						el.currentTime = savedTime;
						this.isPlaying = false;
						this.updatePlaybackState('paused');
						this.updateMediaSession();
					}
				}
			} catch (err) {
				console.warn('[Player] Could not restore last session:', err);
			}

			// Suspend / Sleep Detection Heartbeat (prevents auto-play audio jumpscares on laptop wake)
			let lastHeartbeat = Date.now();
			setInterval(() => {
				const now = Date.now();
				const elapsed = now - lastHeartbeat;
				lastHeartbeat = now;

				// If more than 3000ms elapsed between 500ms intervals, system was suspended/slept
				if (elapsed > 3000 && this.isPlaying && this.localAudioEnabled) {
					console.log(
						'[Player] System resumed from sleep/suspend. Pausing playback to prevent auto-play jumpscares.'
					);
					this.pause();
				}
			}, 500);

			if (typeof document !== 'undefined') {
				document.addEventListener('freeze', () => {
					if (this.isPlaying && this.localAudioEnabled) {
						this.pause();
					}
				});
			}

			// 50ms Companion Clock Interpolation Loop (drives smooth synced lyrics & progress bar when local audio is muted or blocked)
			setInterval(() => {
				this.tickCompanionClock();
			}, 50);

			// 5-second Reference Clock Checkpoint from Active Speaker Device
			setInterval(() => {
				this.sendPeriodicSpeakerCheckpoint();
			}, 5000);

			// Start SSE Real-Time Sync Stream
			this.connectSyncStream();
		}

		el.volume = this.getEffectiveGain();

		el.ontimeupdate = () => {
			if (!this.localAudioEnabled || this.audioUnlockRequired) return;
			this.currentTime = el.currentTime;
			this.remoteRefPositionSec = el.currentTime;
			this.remoteRefServerMs = this.getEstimatedServerNowMs();

			// Throttled persistence: save position every 1 second while playing
			const now = Date.now();
			this.tickListeningStats();
			if (now - this.lastSavedSessionTime > 1000) {
				this.lastSavedSessionTime = now;
				this.persistSessionSnapshot();
			}
			if (now - this.lastNativePlaybackUpdateTime > 2000) {
				this.lastNativePlaybackUpdateTime = now;
				this.updateNativePlaybackState();
			}
		};

		el.ondurationchange = () => {
			if (!isNaN(el.duration) && el.duration > 0) {
				this.duration = el.duration;
			}
		};

		el.onloadedmetadata = () => {
			if (!isNaN(el.duration) && el.duration > 0) {
				this.duration = el.duration;
			}
		};

		el.onplay = () => {
			if (!this.localAudioEnabled) {
				el.pause();
				return;
			}
			this.audioUnlockRequired = false;
			this.isPlaying = true;
			this.statsLastTickMs = Date.now();
			this.updatePlaybackState('playing');
		};

		el.onplaying = () => {
			if (!this.localAudioEnabled) {
				el.pause();
				return;
			}
			this.audioUnlockRequired = false;
			this.isPlaying = true;
			this.statsLastTickMs = Date.now();
			this.updatePlaybackState('playing');
		};

		el.onpause = () => {
			// HTML5 <audio> dispatches `pause` asynchronously in a queued task when we call
			// el.pause() or swap el.src. Never let those internal transition pauses overwrite
			// the room's isPlaying state!
			if (
				!this.localAudioEnabled ||
				this.isApplyingRemoteState ||
				this.isLoadingAudioSrc ||
				this.activeLoadSeq !== null ||
				Date.now() < this.suppressPauseUntilMs ||
				this.audioUnlockRequired
			) {
				return;
			}
			// Ignore the implicit pause fired right when a track reaches its natural end
			if (el.ended) {
				return;
			}
			this.tickListeningStats();
			this.flushListeningStats(false, false);
			this.statsLastTickMs = 0;
			this.isPlaying = false;
			this.updatePlaybackState('paused');
		};

		el.onerror = () => {
			if (!this.localAudioEnabled || this.isLoadingAudioSrc) return;
			const activeTrack = this.currentTrack;
			const currentSeq = this.audioLoadSeq;
			// Attempt up to 2 automatic stream recoveries for transient network drops
			if (this.isPlaying && activeTrack && this.loadedAudioTrackId === activeTrack.id) {
				if (this.audioRetrySeq !== currentSeq) {
					this.audioRetrySeq = currentSeq;
					this.audioRetryCount = 0;
				}
				if (this.audioRetryCount < 2) {
					this.audioRetryCount += 1;
					this.clearAudioRetry();
					const retryDelayMs = this.audioRetryCount === 1 ? 1000 : 2500;
					this.audioRetryTimer = setTimeout(() => {
						if (
							this.audioLoadSeq !== currentSeq ||
							!this.isPlaying ||
							!this.localAudioEnabled ||
							this.currentTrack?.id !== activeTrack.id
						) {
							return;
						}
						const resumePos =
							this.activeRoom?.type === 'shared'
								? this.computeExpectedRemotePositionSec()
								: this.currentTime;
						this.loadedAudioTrackId = null;
						this.syncLocalAudioElement(activeTrack, resumePos, true, true);
					}, retryDelayMs);
					return;
				}
			}
			this.isPlaying = false;
			this.updatePlaybackState('none');
		};

		el.onended = () => {
			if (!this.localAudioEnabled || this.isLoadingAudioSrc || this.isApplyingRemoteState) return;
			const endedTrackId = this.currentTrack?.id ?? null;
			if (!endedTrackId || this.loadedAudioTrackId !== endedTrackId) return;

			this.tickListeningStats();
			this.flushListeningStats(true, false);

			// In a shared Listen Together room with multiple listeners, let the room leader
			// advance immediately so host & guest don't double-skip or fight over shuffle picks.
			// Guests wait briefly and only take over if the leader doesn't advance.
			if (!this.isRoomAdvanceLeader()) {
				this.clearEndedAdvanceFallback();
				this.endedAdvanceFallbackTimer = setTimeout(() => {
					this.endedAdvanceFallbackTimer = null;
					if (
						this.currentTrack?.id === endedTrackId &&
						this.localAudioEnabled &&
						this.audioEl?.ended
					) {
						this.handleTrackEnded();
					}
				}, 1800);
				return;
			}

			this.handleTrackEnded();
		};

		if (!this.statsUnloadBound && typeof window !== 'undefined') {
			this.statsUnloadBound = true;
			window.addEventListener('beforeunload', () => {
				this.tickListeningStats();
				this.flushListeningStats(false, true);
			});
			document.addEventListener('visibilitychange', () => {
				if (document.visibilityState === 'hidden') {
					this.tickListeningStats();
					this.flushListeningStats(false, true);
				}
			});
		}

		this.setupMediaSession();
	}

	private getEstimatedServerNowMs(): number {
		return Date.now() + this.serverClockOffsetMs;
	}

	private updateServerClockOffset(serverNowMs?: number) {
		if (typeof serverNowMs === 'number' && serverNowMs > 0) {
			this.serverClockOffsetMs = serverNowMs - Date.now();
		}
	}

	private computeExpectedRemotePositionSec(): number {
		if (!this.currentTrack) return 0;
		if (!this.isPlaying) return Math.max(0, this.remoteRefPositionSec);
		const elapsedSec = Math.max(
			0,
			(this.getEstimatedServerNowMs() - this.remoteRefServerMs) / 1000
		);
		const pos = this.remoteRefPositionSec + elapsedSec;
		if (this.duration > 0) {
			return Math.min(this.duration, pos);
		}
		return pos;
	}

	private tickCompanionClock() {
		if (!this.currentTrack || !this.isPlaying) return;

		// If local audio is muted (Companion mode) or waiting for user gesture unlock,
		// advance currentTime smoothly from the synchronized server clock reference
		if (!this.localAudioEnabled || this.audioUnlockRequired) {
			const expected = this.computeExpectedRemotePositionSec();
			this.currentTime = expected;
		}
	}

	private sendPeriodicSpeakerCheckpoint() {
		if (
			!this.syncConnected ||
			this.standaloneMode ||
			!this.localAudioEnabled ||
			!this.isPlaying ||
			!this.currentTrack ||
			!this.audioEl ||
			this.audioEl.paused
		) {
			return;
		}

		// Only send periodic checkpoints if there is at least 1 other synced device in the room
		const syncedDevices = this.connectedDevices.filter((d) => !d.isStandalone);
		if (syncedDevices.length <= 1) return;

		// To avoid multiple speakers broadcasting simultaneously, only the first active audio device in the synced group sends the checkpoint
		const audioDevices = syncedDevices.filter((d) => d.isAudioOutput);
		if (audioDevices.length > 0 && audioDevices[0].deviceId !== this.deviceId) {
			return;
		}

		this.broadcastPlaybackState(false);
	}

	connectSyncStream(roomCode?: string) {
		if (typeof window === 'undefined' || !this.deviceId) return;

		if (this.eventSource) {
			try {
				this.eventSource.close();
			} catch {}
			this.eventSource = null;
		}

		if (this.reconnectTimer) {
			clearTimeout(this.reconnectTimer);
			this.reconnectTimer = null;
		}

		// Also check if URL has ?room=CODE
		let effectiveRoomCode = roomCode;
		if (!effectiveRoomCode) {
			try {
				const urlParams = new URLSearchParams(window.location.search);
				const urlRoom = urlParams.get('room');
				if (urlRoom && urlRoom.trim()) {
					effectiveRoomCode = urlRoom.trim().toUpperCase();
				}
			} catch {}
		}

		const params = new URLSearchParams({
			deviceId: this.deviceId,
			deviceName: this.deviceName,
			standalone: this.standaloneMode ? 'true' : 'false'
		});
		if (effectiveRoomCode) {
			params.set('roomCode', effectiveRoomCode);
		}

		const es = new EventSource(`/api/sync/stream?${params.toString()}`);
		this.eventSource = es;

		es.onopen = () => {
			this.syncConnected = true;
		};

		es.addEventListener('welcome', (ev: MessageEvent) => {
			try {
				const data = JSON.parse(ev.data);
				this.updateServerClockOffset(data.serverNowMs);
				this.syncConnected = true;

				if (data.room) this.activeRoom = data.room;
				if (Array.isArray(data.devices)) this.connectedDevices = data.devices;
				if (Array.isArray(data.publicRooms)) this.publicRooms = data.publicRooms;

				if (typeof data.myStandalone === 'boolean') {
					this.standaloneMode = data.myStandalone;
					try {
						localStorage.setItem('traxvault_standalone_mode', data.myStandalone ? 'true' : 'false');
					} catch {}
				}

				if (typeof data.myAudioOutput === 'boolean') {
					this.applyLocalAudioOutputMode(this.standaloneMode ? true : data.myAudioOutput, data.state);
				}

				// Report this browser's actual current volume to Live Sync so it never defaults to 100%
				this.setRemoteDeviceVolume(this.deviceId, this.volume);

				if (this.standaloneMode) {
					if (this.currentTrack) {
						this.broadcastPlaybackState(false);
					}
					return;
				}

				if (data.state && data.state.currentTrack) {
					// In a personal room, if this device just refreshed and was not playing audio on the server,
					// keep the restored track and position paused locally rather than letting the server start it
					this.applyRemotePlaybackState(data.state);
				} else if (this.currentTrack) {
					// Room has no track yet, but this device restored its last session -> seed room state (paused)!
					this.broadcastPlaybackState(false);
				}
			} catch (err) {
				console.warn('[Sync] Failed to parse welcome event:', err);
			}
		});

		es.addEventListener('state_updated', (ev: MessageEvent) => {
			try {
				const data = JSON.parse(ev.data);
				this.updateServerClockOffset(data.serverNowMs);
				if (data.room) this.activeRoom = data.room;
				if (this.standaloneMode) return;
				if (data.state) {
					this.applyRemotePlaybackState(data.state);
				}
			} catch (err) {
				console.warn('[Sync] Failed to parse state_updated event:', err);
			}
		});

		es.addEventListener('devices_updated', (ev: MessageEvent) => {
			try {
				const data = JSON.parse(ev.data);
				this.updateServerClockOffset(data.serverNowMs);
				if (data.room) this.activeRoom = data.room;
				if (Array.isArray(data.devices)) {
					this.connectedDevices = data.devices;
					const myDev = data.devices.find((d: SyncDeviceInfo) => d.deviceId === this.deviceId);
					if (myDev) {
						// If this device locally turned Live Sync OFF, no remote device can force it ON!
						if (this.standaloneMode && myDev.isStandalone === false) {
							this.setStandaloneMode(true);
							return;
						}

						const wasStandalone = this.standaloneMode;
						if (typeof myDev.isStandalone === 'boolean' && myDev.isStandalone !== this.standaloneMode) {
							this.standaloneMode = myDev.isStandalone;
							try {
								localStorage.setItem('traxvault_standalone_mode', myDev.isStandalone ? 'true' : 'false');
							} catch {}
						}
						if (!this.standaloneMode) {
							if (myDev.isAudioOutput !== this.localAudioEnabled) {
								this.applyLocalAudioOutputMode(myDev.isAudioOutput, data.state);
							} else if (wasStandalone && !this.standaloneMode && data.state) {
								this.applyRemotePlaybackState(data.state, true);
							}
						}
					}
				}
			} catch (err) {
				console.warn('[Sync] Failed to parse devices_updated event:', err);
			}
		});

		es.addEventListener('device_volume', (ev: MessageEvent) => {
			try {
				const data = JSON.parse(ev.data);
				if (data.room) this.activeRoom = data.room;
				if (Array.isArray(data.devices)) {
					this.connectedDevices = data.devices;
				}
				if (
					data.targetDeviceId === this.deviceId &&
					data.updatedByDeviceId !== this.deviceId &&
					typeof data.volume === 'number'
				) {
					this.setVolume(data.volume, true);
				}
			} catch (err) {
				console.warn('[Sync] Failed to parse device_volume event:', err);
			}
		});

		es.addEventListener('room_updated', (ev: MessageEvent) => {
			try {
				const data = JSON.parse(ev.data);
				if (data.room) this.activeRoom = data.room;
			} catch {}
		});

		es.addEventListener('lobby_updated', (ev: MessageEvent) => {
			try {
				const data = JSON.parse(ev.data);
				if (Array.isArray(data.publicRooms)) {
					this.publicRooms = data.publicRooms;
				}
			} catch {}
		});

		es.onerror = () => {
			this.syncConnected = false;
			try {
				es.close();
			} catch {}
			if (this.eventSource === es) {
				this.eventSource = null;
			}
			if (!this.reconnectTimer) {
				this.reconnectTimer = setTimeout(() => {
					this.reconnectTimer = null;
					this.connectSyncStream();
				}, 3000);
			}
		};
	}

	private applyLocalAudioOutputMode(enableAudio: boolean, latestState?: SyncPlaybackState) {
		const changed = this.localAudioEnabled !== enableAudio;
		this.localAudioEnabled = enableAudio;

		if (!this.audioEl) return;

		if (!enableAudio) {
			// Switching into Companion / Lyrics Remote mode: mute/pause local <audio> without pausing room state
			this.isApplyingRemoteState = true;
			try {
				if (!this.audioEl.paused) {
					this.audioEl.pause();
				}
				this.audioUnlockRequired = false;
			} finally {
				this.isApplyingRemoteState = false;
			}
		} else if (changed && enableAudio && this.currentTrack) {
			// Switching from Companion mode into Active Audio Output mode: sync & start local <audio>
			if (latestState) {
				this.applyRemotePlaybackState(latestState, true);
			} else {
				const targetPos = this.computeExpectedRemotePositionSec();
				this.syncLocalAudioElement(this.currentTrack, targetPos, this.isPlaying, true);
			}
		}
	}

	getAudioUrl(trackId: number, quality?: 'original' | '320' | '192' | '128'): string {
		const q = quality || this.streamingQuality;
		if (q === 'original') {
			return `/api/tracks/${trackId}/audio`;
		}
		return `/api/tracks/${trackId}/audio?bitrate=${q}&format=mp3`;
	}

	private isAudioSrcCurrent(trackId: number): boolean {
		if (!this.audioEl || !this.audioEl.src) return false;
		if (this.audioEl.src.startsWith('blob:')) {
			return this.loadedAudioTrackId === trackId;
		}
		const expected = this.getAudioUrl(trackId);
		try {
			const currentUrl = new URL(this.audioEl.src, typeof window !== 'undefined' ? window.location.origin : 'http://localhost');
			const expectedUrl = new URL(expected, typeof window !== 'undefined' ? window.location.origin : 'http://localhost');
			return currentUrl.pathname === expectedUrl.pathname && currentUrl.search === expectedUrl.search;
		} catch {
			return this.audioEl.src.includes(expected);
		}
	}

	async loadAudioSourceForTrack(track: Track): Promise<string> {
		try {
			const offlineTrack = await offlineStorage.getOfflineTrack(track.id);
			if (offlineTrack && offlineTrack.audio_blob) {
				this.isCurrentTrackOffline = true;
				return offlineStorage.getBlobUrlForTrack(offlineTrack);
			}
		} catch (err) {
			console.warn('[Player] Error querying offline storage:', err);
		}
		this.isCurrentTrackOffline = false;
		return this.getAudioUrl(track.id);
	}

	setStreamingQuality(quality: 'original' | '320' | '192' | '128') {
		if (this.streamingQuality === quality) return;
		this.streamingQuality = quality;
		if (typeof localStorage !== 'undefined') {
			try {
				localStorage.setItem('traxvault_streaming_quality', quality);
			} catch {}
		}

		// If audio element is currently loaded, seamlessly reload source preserving current seek
		if (this.audioEl && this.currentTrack && this.loadedAudioTrackId === this.currentTrack.id) {
			const pos = this.currentTime;
			const wasPlaying = this.isPlaying;
			const newSrc = this.getAudioUrl(this.currentTrack.id);
			this.audioEl.src = newSrc;
			this.audioEl.currentTime = pos;
			if (wasPlaying && this.localAudioEnabled) {
				this.audioEl.play().catch(() => {});
			}
		}
	}

	private syncLocalAudioElement(
		track: Track,
		targetPositionSec: number,
		shouldPlay: boolean,
		forceSeek = false
	) {
		if (!this.audioEl || !this.localAudioEnabled) return;

		const needsSrcLoad =
			this.loadedAudioTrackId !== track.id ||
			!this.isAudioSrcCurrent(track.id);

		if (needsSrcLoad) {
			const seq = ++this.audioLoadSeq;
			this.activeLoadSeq = seq;
			this.loadedAudioTrackId = track.id;
			this.clearAudioRetry();

			// Pause any previous track immediately while swapping src so it cannot fire a stale onended.
			// Keep activeLoadSeq set across the async load + suppressPauseUntilMs so the browser's
			// queued asynchronous `pause` event never resets this.isPlaying to false!
			this.suppressPauseUntilMs = Date.now() + 600;
			this.isLoadingAudioSrc = true;
			try {
				if (!this.audioEl.paused) {
					this.audioEl.pause();
				}
			} catch {}
			this.isLoadingAudioSrc = false;

			this.loadAudioSourceForTrack(track).then((src) => {
				if (
					!this.audioEl ||
					seq !== this.audioLoadSeq ||
					!this.localAudioEnabled ||
					this.currentTrack?.id !== track.id
				) {
					if (this.activeLoadSeq === seq) this.activeLoadSeq = null;
					return;
				}
				const el = this.audioEl;
				const wantPlay = shouldPlay && this.isPlaying;
				const liveTargetPos =
					wantPlay && this.remoteRefServerMs > 0
						? this.computeExpectedRemotePositionSec()
						: Math.max(0, targetPositionSec);

				this.suppressPauseUntilMs = Date.now() + 500;
				this.isLoadingAudioSrc = true;
				try {
					el.src = src;
					if (liveTargetPos > 0.25) {
						const applySeek = () => {
							if (seq !== this.audioLoadSeq || this.currentTrack?.id !== track.id) return;
							try {
								const freshPos =
									this.isPlaying && this.remoteRefServerMs > 0
										? this.computeExpectedRemotePositionSec()
										: liveTargetPos;
								const clamped =
									el.duration && Number.isFinite(el.duration)
										? Math.min(freshPos, Math.max(0, el.duration - 0.5))
										: freshPos;
								el.currentTime = Math.max(0, clamped);
							} catch {}
						};
						if (el.readyState >= 1) {
							applySeek();
						} else {
							el.addEventListener('loadedmetadata', applySeek, { once: true });
						}
					}
				} finally {
					this.isLoadingAudioSrc = false;
				}

				if (wantPlay) {
					el.play()
						.then(() => {
							if (this.activeLoadSeq === seq) this.activeLoadSeq = null;
							if (seq !== this.audioLoadSeq) return;
							this.audioUnlockRequired = false;
							this.isPlaying = true;
						})
						.catch((err: any) => {
							if (this.activeLoadSeq === seq) this.activeLoadSeq = null;
							if (seq !== this.audioLoadSeq) return;
							if (err?.name === 'AbortError') return;
							if (err?.name === 'NotAllowedError') {
								this.audioUnlockRequired = true;
								this.isPlaying = true;
							} else {
								// Transient load error: retry once when audio buffers enough to play
								const retryOnCanPlay = () => {
									if (seq !== this.audioLoadSeq || !this.isPlaying || !this.localAudioEnabled) return;
									el.play().catch(() => {});
								};
								el.addEventListener('canplay', retryOnCanPlay, { once: true });
							}
						});
				} else {
					if (this.activeLoadSeq === seq) this.activeLoadSeq = null;
				}
			});
			return;
		} else {
			const drift = Math.abs(this.audioEl.currentTime - targetPositionSec);
			if (forceSeek || drift > 0.35) {
				try {
					this.audioEl.currentTime = Math.max(0, targetPositionSec);
				} catch {}
			}
		}

		if (shouldPlay) {
			if (this.audioEl.paused) {
				this.audioEl
					.play()
					.then(() => {
						this.audioUnlockRequired = false;
						this.isPlaying = true;
					})
					.catch((err: any) => {
						if (err?.name === 'AbortError') return;
						// Browser blocked unprompted autoplay; keep isPlaying=true for companion lyrics
						// and prompt user for 1-click audio unlock
						this.audioUnlockRequired = true;
						this.isPlaying = true;
					});
			}
		} else {
			this.activeLoadSeq = null;
			this.suppressPauseUntilMs = Date.now() + 300;
			if (!this.audioEl.paused) {
				this.audioEl.pause();
			}
			this.audioUnlockRequired = false;
		}
	}

	private applyRemotePlaybackState(state: SyncPlaybackState, forceAudioSync = false) {
		// If this state update was just broadcast by this exact device and we aren't forcing an audio mode switch,
		// ignore the echoed SSE packet so we don't mutate reactive object references or jitter currentTime.
		if (state.updatedByDeviceId === this.deviceId && !forceAudioSync) {
			return;
		}

		this.isApplyingRemoteState = true;
		try {
			this.lastSyncUpdatedBy = state.updatedByUsername || null;
			this.remoteRefPositionSec = Math.max(0, state.positionSec || 0);
			this.remoteRefServerMs = state.updatedAtServerMs || this.getEstimatedServerNowMs();

			const trackChanged = (this.currentTrack?.id ?? null) !== (state.currentTrack?.id ?? null);
			if (trackChanged) {
				this.clearEndedAdvanceFallback();
				this.clearAudioRetry();
				this.currentTrack = state.currentTrack;
			}

			if (state.currentAlbum) {
				const albumChanged =
					!this.currentAlbum ||
					(this.currentAlbum.id ?? 0) !== (state.currentAlbum.id ?? 0) ||
					this.currentAlbum.title !== state.currentAlbum.title ||
					this.currentAlbum.cover_url !== state.currentAlbum.cover_url;
				if (albumChanged) {
					this.currentAlbum = {
						id: state.currentAlbum.id ?? 0,
						musicbrainz_id: null,
						title: state.currentAlbum.title,
						artist: state.currentAlbum.artist,
						release_year: null,
						genre: null,
						cover_url: state.currentAlbum.cover_url,
						media_type: null,
						notes: null,
						created_at: '',
						updated_at: '',
						tracks: state.activeQueue || []
					};
				}
			} else if (this.currentAlbum !== null && !state.currentTrack) {
				this.currentAlbum = null;
			}

			if (Array.isArray(state.activeQueue)) {
				const queueChanged =
					this.activeQueue.length !== state.activeQueue.length ||
					this.activeQueue.some((t, idx) => t.id !== state.activeQueue[idx]?.id);
				if (queueChanged) {
					this.activeQueue = state.activeQueue;
				}
			}
			if (typeof state.queueIndex === 'number' && this.queueIndex !== state.queueIndex) {
				this.queueIndex = state.queueIndex;
			}
			if (typeof state.userQueueCount === 'number' && this.userQueueCount !== state.userQueueCount) {
				this.userQueueCount = Math.max(0, state.userQueueCount);
			}
			if (typeof state.shuffleEnabled === 'boolean' && this.shuffleEnabled !== state.shuffleEnabled) {
				this.shuffleEnabled = state.shuffleEnabled;
			}
			if (state.repeatMode && this.repeatMode !== state.repeatMode) {
				this.repeatMode = state.repeatMode;
			}

			const fallbackDuration =
				state.currentTrack?.duration_ms && state.currentTrack.duration_ms > 0
					? state.currentTrack.duration_ms / 1000
					: 0;
			if (state.durationSec && state.durationSec > 0) {
				this.duration = state.durationSec;
			} else if (fallbackDuration > 0 && (trackChanged || this.duration === 0)) {
				this.duration = fallbackDuration;
			}

			this.isPlaying = Boolean(state.isPlaying);
			const targetPos = this.computeExpectedRemotePositionSec();
			if (!this.localAudioEnabled || Math.abs(this.currentTime - targetPos) > 0.35 || trackChanged) {
				this.currentTime = targetPos;
			}

			if (state.currentTrack) {
				if (this.localAudioEnabled) {
					this.syncLocalAudioElement(
						state.currentTrack,
						targetPos,
						this.isPlaying,
						trackChanged || forceAudioSync
					);
				} else if (this.audioEl && !this.audioEl.paused) {
					this.audioEl.pause();
				}

				if (trackChanged && typeof document !== 'undefined') {
					const artist =
						state.currentTrack.artist ||
						(this.currentAlbum ? this.currentAlbum.artist : 'Trax Vault');
					document.title = `${state.currentTrack.title} • ${artist} | Trax Vault`;
				}
			} else {
				if (this.audioEl && !this.audioEl.paused) {
					this.audioEl.pause();
				}
			}

			if (trackChanged) {
				this.updateMediaSession();
			}

			this.persistSessionSnapshot();
		} finally {
			this.isApplyingRemoteState = false;
		}
	}

	private async broadcastPlaybackState(activateLocalAudioIfNone = true) {
		if (this.isApplyingRemoteState || !this.deviceId || typeof fetch === 'undefined') return;

		const durationSec =
			this.duration > 0
				? this.duration
				: this.currentTrack?.duration_ms
					? this.currentTrack.duration_ms / 1000
					: 0;

		const statePayload: Partial<SyncPlaybackState> = {
			currentTrack: this.currentTrack,
			currentAlbum: this.currentAlbum
				? {
						id: this.currentAlbum.id,
						title: this.currentAlbum.title,
						artist: this.currentAlbum.artist,
						cover_url: this.currentAlbum.cover_url
					}
				: null,
			activeQueue: this.activeQueue,
			queueIndex: this.queueIndex,
			userQueueCount: this.userQueueCount,
			isPlaying: this.isPlaying,
			positionSec: this.currentTime,
			durationSec,
			shuffleEnabled: this.shuffleEnabled,
			repeatMode: this.repeatMode
		};

		try {
			const res = await fetch('/api/sync', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					action: 'update_state',
					deviceId: this.deviceId,
					deviceName: this.deviceName,
					state: statePayload,
					activateLocalAudioIfNone
				})
			});
			if (res.ok) {
				const data = await res.json();
				this.updateServerClockOffset(data.serverNowMs);
			}
		} catch (err) {
			console.warn('[Sync] Failed to broadcast playback state:', err);
		}
	}

	unlockAudioPlayback() {
		if (!this.currentTrack) return;
		this.localAudioEnabled = true;
		this.audioUnlockRequired = false;
		const targetPos = this.computeExpectedRemotePositionSec();
		this.syncLocalAudioElement(this.currentTrack, targetPos, this.isPlaying, true);
	}

	async setLocalAudioMode(enableAudio: boolean, exclusive = false, targetDeviceId?: string) {
		const targetId = targetDeviceId || this.deviceId;
		if (targetId === this.deviceId) {
			this.standaloneMode = false;
			try {
				localStorage.setItem('traxvault_standalone_mode', 'false');
			} catch {}
			this.applyLocalAudioOutputMode(enableAudio);
		}

		try {
			const res = await fetch('/api/sync', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					action: 'set_device_audio',
					deviceId: this.deviceId,
					targetDeviceId: targetId,
					isAudioOutput: enableAudio,
					exclusive
				})
			});
			const data = await res.json();
			if (res.ok) {
				this.updateServerClockOffset(data.serverNowMs);
				if (data.room) this.activeRoom = data.room;
				if (Array.isArray(data.devices)) this.connectedDevices = data.devices;
				if (!this.standaloneMode && data.state && data.state.currentTrack) {
					this.applyRemotePlaybackState(data.state, true);
				}
			}
		} catch (err) {
			console.warn('[Sync] Failed to set device audio mode:', err);
		}
	}

	setLiveSync(enabled: boolean, targetDeviceId?: string) {
		return this.setStandaloneMode(!enabled, targetDeviceId);
	}

	async setStandaloneMode(isStandalone: boolean, targetDeviceId?: string) {
		const targetId = targetDeviceId || this.deviceId;
		if (targetId === this.deviceId) {
			const wasCompanion = !this.localAudioEnabled;
			this.standaloneMode = isStandalone;
			try {
				localStorage.setItem('traxvault_standalone_mode', isStandalone ? 'true' : 'false');
			} catch {}
			if (isStandalone) {
				this.localAudioEnabled = true;
				if (wasCompanion) {
					// Switching off sync from Companion mode: NEVER blast audio!
					// Keep playback paused locally until the user explicitly hits play.
					this.isPlaying = false;
					this.updatePlaybackState('paused');
					if (this.audioEl && !this.audioEl.paused) {
						this.audioEl.pause();
					}
					this.persistSessionSnapshot();
				}
			}
		}

		try {
			const res = await fetch('/api/sync', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					action: 'set_device_standalone',
					deviceId: this.deviceId,
					targetDeviceId: targetId,
					isStandalone
				})
			});
			const data = await res.json();
			if (res.ok) {
				this.updateServerClockOffset(data.serverNowMs);
				if (data.room) this.activeRoom = data.room;
				if (Array.isArray(data.devices)) this.connectedDevices = data.devices;
				if (!isStandalone && targetId === this.deviceId && data.state && data.state.currentTrack) {
					this.applyRemotePlaybackState(data.state, true);
				}
			}
		} catch (err) {
			console.warn('[Sync] Failed to set standalone mode:', err);
		}
	}

	async syncWithDevice(targetDeviceId: string, audioOutputOnCaller?: boolean) {
		this.standaloneMode = false;
		try {
			localStorage.setItem('traxvault_standalone_mode', 'false');
		} catch {}
		if (typeof audioOutputOnCaller === 'boolean') {
			this.localAudioEnabled = audioOutputOnCaller;
		}

		try {
			const res = await fetch('/api/sync', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					action: 'sync_with_device',
					deviceId: this.deviceId,
					targetDeviceId,
					audioOutputOnCaller
				})
			});
			const data = await res.json();
			if (res.ok) {
				this.updateServerClockOffset(data.serverNowMs);
				if (data.room) this.activeRoom = data.room;
				if (Array.isArray(data.devices)) this.connectedDevices = data.devices;
				if (data.state && data.state.currentTrack) {
					this.applyRemotePlaybackState(data.state, true);
				}
			}
		} catch (err) {
			console.warn('[Sync] Failed to sync with target device:', err);
		}
	}

	async updateDeviceName(newName: string) {
		const clean = newName.trim().slice(0, 50);
		if (!clean) return;
		this.deviceName = clean;
		try {
			localStorage.setItem('traxvault_device_name', clean);
		} catch {}

		try {
			const res = await fetch('/api/sync', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					action: 'rename_device',
					deviceId: this.deviceId,
					deviceName: clean
				})
			});
			const data = await res.json();
			if (res.ok && Array.isArray(data.devices)) {
				this.connectedDevices = data.devices;
			}
		} catch (err) {
			console.warn('[Sync] Failed to rename device:', err);
		}
	}

	async createListeningRoom(options: {
		roomName: string;
		isPublic: boolean;
		allowGuestControl: boolean;
	}): Promise<{ ok: boolean; error?: string; code?: string | null }> {
		try {
			const durationSec =
				this.duration > 0
					? this.duration
					: this.currentTrack?.duration_ms
						? this.currentTrack.duration_ms / 1000
						: 0;

			const res = await fetch('/api/sync', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					action: 'create_room',
					deviceId: this.deviceId,
					deviceName: this.deviceName,
					roomName: options.roomName,
					isPublic: options.isPublic,
					allowGuestControl: options.allowGuestControl,
					initialState: {
						currentTrack: this.currentTrack,
						currentAlbum: this.currentAlbum
							? {
									id: this.currentAlbum.id,
									title: this.currentAlbum.title,
									artist: this.currentAlbum.artist,
									cover_url: this.currentAlbum.cover_url
								}
							: null,
						activeQueue: this.activeQueue,
						queueIndex: this.queueIndex,
						isPlaying: this.isPlaying,
						positionSec: this.currentTime,
						durationSec,
						shuffleEnabled: this.shuffleEnabled,
						repeatMode: this.repeatMode
					}
				})
			});
			const data = await res.json();
			if (!res.ok) {
				return { ok: false, error: data.error || 'Failed to create room.' };
			}
			this.updateServerClockOffset(data.serverNowMs);
			if (data.room) this.activeRoom = data.room;
			if (Array.isArray(data.devices)) this.connectedDevices = data.devices;
			if (Array.isArray(data.publicRooms)) this.publicRooms = data.publicRooms;
			this.localAudioEnabled = true;
			return { ok: true, code: data.room?.code };
		} catch (err: any) {
			return { ok: false, error: err?.message || 'Network error creating room.' };
		}
	}

	async joinListeningRoom(roomCode: string): Promise<{ ok: boolean; error?: string }> {
		try {
			const res = await fetch('/api/sync', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					action: 'join_room',
					deviceId: this.deviceId,
					deviceName: this.deviceName,
					roomCode: roomCode.trim().toUpperCase()
				})
			});
			const data = await res.json();
			if (!res.ok) {
				return { ok: false, error: data.error || 'Could not join room.' };
			}
			this.updateServerClockOffset(data.serverNowMs);
			if (data.room) this.activeRoom = data.room;
			if (Array.isArray(data.devices)) this.connectedDevices = data.devices;
			if (Array.isArray(data.publicRooms)) this.publicRooms = data.publicRooms;
			this.applyLocalAudioOutputMode(true, data.state);
			if (data.state) {
				this.applyRemotePlaybackState(data.state, true);
			}
			return { ok: true };
		} catch (err: any) {
			return { ok: false, error: err?.message || 'Network error joining room.' };
		}
	}

	async leaveListeningRoom(): Promise<void> {
		try {
			const res = await fetch('/api/sync', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					action: 'leave_room',
					deviceId: this.deviceId
				})
			});
			const data = await res.json();
			if (res.ok) {
				this.updateServerClockOffset(data.serverNowMs);
				if (data.room) this.activeRoom = data.room;
				if (Array.isArray(data.devices)) this.connectedDevices = data.devices;
				if (Array.isArray(data.publicRooms)) this.publicRooms = data.publicRooms;
			}
		} catch (err) {
			console.warn('[Sync] Failed to leave room:', err);
		}
	}

	async updateRoomSettings(settings: {
		isPublic?: boolean;
		allowGuestControl?: boolean;
		name?: string;
	}): Promise<void> {
		try {
			const res = await fetch('/api/sync', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					action: 'update_room_settings',
					deviceId: this.deviceId,
					...settings
				})
			});
			const data = await res.json();
			if (res.ok && data.room) {
				this.activeRoom = data.room;
				if (Array.isArray(data.publicRooms)) this.publicRooms = data.publicRooms;
			}
		} catch (err) {
			console.warn('[Sync] Failed to update room settings:', err);
		}
	}

	async refreshPublicRooms(): Promise<void> {
		try {
			const res = await fetch(`/api/sync?deviceId=${encodeURIComponent(this.deviceId)}`);
			if (res.ok) {
				const data = await res.json();
				if (Array.isArray(data.publicRooms)) {
					this.publicRooms = data.publicRooms;
				}
			}
		} catch {}
	}

	openSyncModal(tab: 'devices' | 'rooms' = 'devices') {
		this.syncModalTab = tab;
		this.showSyncModal = true;
		this.refreshPublicRooms();
	}

	closeSyncModal() {
		this.showSyncModal = false;
	}

	private updatePlaybackState(state: 'playing' | 'paused' | 'none') {
		if (typeof navigator !== 'undefined' && 'mediaSession' in navigator) {
			try {
				navigator.mediaSession.playbackState = state;
			} catch {}
		}
		this.updateNativePlaybackState();
	}

	private setupMediaSession() {
		if (typeof window !== 'undefined') {
			(window as any).player = this;
			(window as any).__traxLockScreenAction = (action: string, param?: any) => {
				switch (action) {
					case 'togglePlay':
						this.togglePlay();
						break;
					case 'play':
						this.play();
						break;
					case 'pause':
						this.pause();
						break;
					case 'playNext':
						this.nextTrack();
						break;
					case 'playPrevious':
						this.previousTrack();
						break;
					case 'seekTo':
						if (typeof param === 'number') {
							this.seekTo(param);
						}
						break;
					case 'stop':
						this.pause();
						break;
				}
				return true;
			};
		}

		if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) return;

		try {
			navigator.mediaSession.setActionHandler('play', () => this.play());
			navigator.mediaSession.setActionHandler('pause', () => this.pause());
			navigator.mediaSession.setActionHandler('stop', () => this.pause());
			navigator.mediaSession.setActionHandler('previoustrack', () => this.previousTrack());
			navigator.mediaSession.setActionHandler('nexttrack', () => this.nextTrack());
			navigator.mediaSession.setActionHandler('seekto', (details) => {
				if (details.seekTime !== undefined) {
					this.seekTo(details.seekTime);
				}
			});
		} catch (err) {
			console.warn('[MediaSession] Action handler setup error:', err);
		}
	}

	get currentCoverUrl(): string | null {
		return this.currentTrack?.cover_url || this.currentTrack?.album_cover_url || this.currentAlbum?.cover_url || null;
	}

	private updateNativePlaybackState() {
		if (typeof window === 'undefined') return;
		const native = (window as any).TraxNative;
		if (!native || typeof native.updatePlaybackState !== 'function') return;

		if (!this.currentTrack) {
			try {
				native.stopMediaNotification();
			} catch {}
			return;
		}

		const title = this.currentTrack.title || 'Unknown Title';
		const artist =
			this.currentTrack.artist ||
			(this.currentTrack as any).album_artist ||
			(this.currentAlbum ? this.currentAlbum.artist : 'Unknown Artist');
		const album = this.currentAlbum ? this.currentAlbum.title : '';

		let coverUrl = '';
		const rawCover = this.currentCoverUrl;
		if (rawCover) {
			coverUrl = rawCover;
			if (coverUrl.startsWith('/')) {
				coverUrl = window.location.origin + coverUrl;
			}
		}

		const isPlaying = this.isPlaying;
		const positionMs = Math.round(this.currentTime * 1000);
		const durationMs = Math.round(
			(this.duration || (this.currentTrack.duration_ms ? this.currentTrack.duration_ms / 1000 : 0)) * 1000
		);

		try {
			native.updatePlaybackState(title, artist, album, coverUrl, isPlaying, positionMs, durationMs);
		} catch (err) {
			console.warn('[NativeMedia] Failed to update native playback state:', err);
		}
	}

	private updateMediaSession() {
		if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) {
			this.updateNativePlaybackState();
			return;
		}

		if (!this.currentTrack) {
			try {
				navigator.mediaSession.metadata = null;
				navigator.mediaSession.playbackState = 'none';
			} catch {}
			this.updateNativePlaybackState();
			return;
		}

		const artist =
			this.currentTrack.artist ||
			(this.currentTrack as any).album_artist ||
			(this.currentAlbum ? this.currentAlbum.artist : 'Trax Vault');
		const albumTitle = this.currentAlbum ? this.currentAlbum.title : 'Trax Vault';
		const artworkUrl = this.currentCoverUrl;

		try {
			navigator.mediaSession.metadata = new MediaMetadata({
				title: this.currentTrack.title,
				artist: artist,
				album: albumTitle,
				artwork: artworkUrl
					? [
							{ src: artworkUrl, sizes: '300x300', type: 'image/jpeg' },
							{ src: artworkUrl, sizes: '512x512', type: 'image/jpeg' }
						]
					: []
			});
			navigator.mediaSession.playbackState = this.isPlaying ? 'playing' : 'paused';
		} catch (err) {
			console.warn('[MediaSession] Failed to update metadata:', err);
		}
		this.updateNativePlaybackState();
	}

	playTrack(track: Track, album?: PlayerAlbum, queue?: Track[], explicitIndex?: number, startTimeSec?: number) {
		// Flush previous track's listening stats before switching
		if (this.statsTrackId && this.statsTrackId !== track.id) {
			this.tickListeningStats();
			this.flushListeningStats(true, false);
		}
		this.resetListeningSession(track);

		const isSameQueueRef = Boolean(queue && queue === this.activeQueue);
		this.currentTrack = track;
		if (album) {
			this.currentAlbum = album;
		}

		if (queue && queue.length > 0) {
			if (!isSameQueueRef) {
				this.activeQueue = [...queue];
				this.userQueueCount = 0;
			}
		} else if (this.currentAlbum && this.currentAlbum.tracks.length > 0) {
			this.activeQueue = [...this.currentAlbum.tracks];
			this.userQueueCount = 0;
		} else if (this.activeQueue.length === 0 || !this.activeQueue.some((t) => t.id === track.id)) {
			this.activeQueue = [track];
			this.userQueueCount = 0;
		}

		if (
			typeof explicitIndex === 'number' &&
			explicitIndex >= 0 &&
			explicitIndex < this.activeQueue.length
		) {
			this.queueIndex = explicitIndex;
		} else {
			this.queueIndex = this.activeQueue.findIndex((t) => t.id === track.id);
			if (this.queueIndex === -1 && this.activeQueue.length > 0) {
				this.queueIndex = 0;
			}
		}

		if (this.historyTrackIds.length > 50) this.historyTrackIds.shift();
		this.historyTrackIds.push(track.id);

		const initialStart = typeof startTimeSec === 'number' && startTimeSec > 0 ? startTimeSec : 0;
		this.currentTime = initialStart;
		this.duration =
			track.duration_ms && track.duration_ms > 0 ? track.duration_ms / 1000 : this.duration;
		this.remoteRefPositionSec = initialStart;
		this.remoteRefServerMs = this.getEstimatedServerNowMs();

		// If no device in the room is currently set to output audio, enable local audio on this device
		const anyAudioDevice = this.connectedDevices.some((d) => d.isAudioOutput);
		if (!this.localAudioEnabled && !anyAudioDevice) {
			this.localAudioEnabled = true;
		}

		this.clearEndedAdvanceFallback();
		this.clearAudioRetry();

		// Mark playing BEFORE broadcasting so room peers immediately receive isPlaying: true
		// (especially critical when playTrack is triggered from onended -> nextTrack!)
		this.isPlaying = true;
		this.audioUnlockRequired = false;

		if (this.audioEl && this.localAudioEnabled) {
			const seq = ++this.audioLoadSeq;
			this.activeLoadSeq = seq;
			this.loadedAudioTrackId = track.id;

			this.suppressPauseUntilMs = Date.now() + 600;
			this.isLoadingAudioSrc = true;
			try {
				if (!this.audioEl.paused) {
					this.audioEl.pause();
				}
			} catch {}
			this.isLoadingAudioSrc = false;

			this.loadAudioSourceForTrack(track).then((src) => {
				if (!this.audioEl || seq !== this.audioLoadSeq || this.currentTrack?.id !== track.id) {
					if (this.activeLoadSeq === seq) this.activeLoadSeq = null;
					return;
				}
				const el = this.audioEl;
				this.suppressPauseUntilMs = Date.now() + 500;
				this.isLoadingAudioSrc = true;
				try {
					if (initialStart > 0) {
						const applyInitialSeek = () => {
							if (seq !== this.audioLoadSeq || this.currentTrack?.id !== track.id) return;
							try {
								const target = el.duration && Number.isFinite(el.duration)
									? Math.min(initialStart, Math.max(0, el.duration - 0.5))
									: initialStart;
								el.currentTime = target;
								this.currentTime = target;
							} catch {}
						};
						el.addEventListener('loadedmetadata', applyInitialSeek, { once: true });
					}
					el.src = src;
				} finally {
					this.isLoadingAudioSrc = false;
				}

				if (!this.isPlaying) {
					if (this.activeLoadSeq === seq) this.activeLoadSeq = null;
					return;
				}

				el.play()
					.then(() => {
						if (this.activeLoadSeq === seq) this.activeLoadSeq = null;
						if (seq !== this.audioLoadSeq) return;
						this.audioUnlockRequired = false;
						this.isPlaying = true;
						this.updatePlaybackState('playing');
					})
					.catch((err: any) => {
						if (this.activeLoadSeq === seq) this.activeLoadSeq = null;
						if (seq !== this.audioLoadSeq) return;
						if (err?.name === 'AbortError') return;
						console.warn('Playback error:', err);
						if (err?.name === 'NotAllowedError') {
							this.audioUnlockRequired = true;
							this.isPlaying = true;
						} else {
							const retryOnCanPlay = () => {
								if (seq !== this.audioLoadSeq || !this.isPlaying || !this.localAudioEnabled) return;
								el.play().catch(() => {});
							};
							el.addEventListener('canplay', retryOnCanPlay, { once: true });
						}
					});
			});
		}

		if (typeof document !== 'undefined') {
			const artist =
				track.artist || (track as any).album_artist || (this.currentAlbum ? this.currentAlbum.artist : 'Trax Vault');
			document.title = `${track.title} • ${artist} | Trax Vault`;
		}

		this.updateMediaSession();
		this.persistSessionSnapshot();
		this.broadcastPlaybackState(true);
	}

	playPlaylist(
		playlist: { id: number; name: string; comment?: string | null; cover_url?: string | null },
		tracks: Track[],
		startIndex: number = 0
	) {
		if (!tracks || tracks.length === 0) return;
		const safeIndex = Math.max(0, Math.min(startIndex, tracks.length - 1));

		const syntheticAlbum: PlayerAlbum = {
			id: -playlist.id,
			musicbrainz_id: null,
			title: playlist.name,
			artist: 'Playlist',
			release_year: null,
			genre: null,
			cover_url: playlist.cover_url || tracks[0]?.album_cover_url || null,
			media_type: 'Playlist',
			notes: playlist.comment || null,
			created_at: '',
			updated_at: '',
			tracks
		};

		this.playTrack(tracks[safeIndex], syntheticAlbum, tracks);
	}

	play() {
		if (!this.currentTrack) {
			if (this.activeQueue.length > 0) {
				this.playTrack(this.activeQueue[0]);
			}
			return;
		}

		const anyAudioDevice = this.connectedDevices.some((d) => d.isAudioOutput);
		if (!this.localAudioEnabled && !anyAudioDevice) {
			this.localAudioEnabled = true;
		}

		this.remoteRefPositionSec = this.currentTime;
		this.remoteRefServerMs = this.getEstimatedServerNowMs();

		if (this.localAudioEnabled && this.audioEl) {
			if (!this.isAudioSrcCurrent(this.currentTrack.id)) {
				this.loadedAudioTrackId = this.currentTrack.id;
				this.loadAudioSourceForTrack(this.currentTrack).then((src) => {
					if (!this.audioEl) return;
					this.audioEl.src = src;
					this.audioEl.currentTime = Math.max(0, this.currentTime);
					this.audioEl
						.play()
						.then(() => {
							this.audioUnlockRequired = false;
							this.isPlaying = true;
							this.updatePlaybackState('playing');
							this.broadcastPlaybackState(true);
						})
						.catch((e) => {
							console.warn('Play error:', e);
							this.isPlaying = false;
							this.updatePlaybackState('paused');
						});
				});
				return;
			}
			this.audioEl
				.play()
				.then(() => {
					this.audioUnlockRequired = false;
					this.isPlaying = true;
					this.updatePlaybackState('playing');
					this.broadcastPlaybackState(true);
				})
				.catch((e) => {
					console.warn('Play error:', e);
					this.isPlaying = false;
					this.updatePlaybackState('paused');
				});
		} else {
			// Companion Mode: remotely resume playback on active speaker device
			this.isPlaying = true;
			this.updatePlaybackState('playing');
			this.broadcastPlaybackState(true);
		}
	}

	pause() {
		this.clearEndedAdvanceFallback();
		this.clearAudioRetry();
		this.activeLoadSeq = null;
		this.suppressPauseUntilMs = Date.now() + 250;
		if (this.audioEl && !this.audioEl.paused) {
			this.audioEl.pause();
		}
		this.isPlaying = false;
		this.remoteRefPositionSec = this.currentTime;
		this.remoteRefServerMs = this.getEstimatedServerNowMs();
		this.updatePlaybackState('paused');
		this.persistSessionSnapshot();
		this.broadcastPlaybackState(false);
		this.updateNativePlaybackState();
	}

	togglePlay() {
		if (this.audioUnlockRequired && this.localAudioEnabled) {
			this.unlockAudioPlayback();
			return;
		}
		if (this.isPlaying) {
			this.pause();
		} else {
			this.play();
		}
	}

	private handleTrackEnded() {
		if (this.repeatMode === 'one' && this.currentTrack) {
			this.currentTime = 0;
			this.remoteRefPositionSec = 0;
			this.remoteRefServerMs = this.getEstimatedServerNowMs();
			if (this.audioEl && this.localAudioEnabled) {
				this.audioEl.currentTime = 0;
				this.audioEl.play().catch((e) => console.warn(e));
			}
			this.isPlaying = true;
			this.broadcastPlaybackState(false);
			return;
		}
		this.nextTrack();
	}

	addToQueue(track: Track) {
		if (!this.currentTrack || this.activeQueue.length === 0) {
			this.playTrack(track, undefined, [track], 0);
			return;
		}
		const curIdx = Math.max(0, this.queueIndex);
		const insertIdx = Math.min(curIdx + 1 + this.userQueueCount, this.activeQueue.length);
		const nextQueue = [...this.activeQueue];
		nextQueue.splice(insertIdx, 0, track);
		this.activeQueue = nextQueue;
		this.userQueueCount += 1;
		this.persistSessionSnapshot();
		this.broadcastPlaybackState(false);
	}

	playNext(track: Track) {
		if (!this.currentTrack || this.activeQueue.length === 0) {
			this.playTrack(track, undefined, [track], 0);
			return;
		}
		const curIdx = Math.max(0, this.queueIndex);
		const insertIdx = Math.min(curIdx + 1, this.activeQueue.length);
		const nextQueue = [...this.activeQueue];
		nextQueue.splice(insertIdx, 0, track);
		this.activeQueue = nextQueue;
		this.userQueueCount += 1;
		this.persistSessionSnapshot();
		this.broadcastPlaybackState(false);
	}

	clearUserQueue() {
		if (this.userQueueCount <= 0) return;
		const start = Math.max(0, this.queueIndex) + 1;
		const nextQueue = [...this.activeQueue];
		nextQueue.splice(start, this.userQueueCount);
		this.activeQueue = nextQueue;
		this.userQueueCount = 0;
		this.persistSessionSnapshot();
		this.broadcastPlaybackState(false);
	}

	removeFromQueue(absIndex: number) {
		if (absIndex < 0 || absIndex >= this.activeQueue.length || absIndex === this.queueIndex) return;
		const curIdx = Math.max(0, this.queueIndex);
		if (absIndex > curIdx && absIndex <= curIdx + this.userQueueCount) {
			this.userQueueCount = Math.max(0, this.userQueueCount - 1);
		} else if (absIndex < curIdx) {
			this.queueIndex = Math.max(0, this.queueIndex - 1);
		}
		const nextQueue = [...this.activeQueue];
		nextQueue.splice(absIndex, 1);
		this.activeQueue = nextQueue;
		this.persistSessionSnapshot();
		this.broadcastPlaybackState(false);
	}

	jumpToQueueIndex(absIndex: number) {
		if (absIndex < 0 || absIndex >= this.activeQueue.length) return;
		const curIdx = Math.max(0, this.queueIndex);
		if (absIndex > curIdx && this.userQueueCount > 0) {
			this.userQueueCount = Math.max(0, this.userQueueCount - (absIndex - curIdx));
		} else if (absIndex < curIdx) {
			this.userQueueCount = 0;
		}
		const target = this.activeQueue[absIndex];
		if (target) {
			this.playTrack(target, this.currentAlbum || undefined, this.activeQueue, absIndex);
		}
	}

	reorderQueue(fromAbsIndex: number, toAbsIndex: number) {
		const curIdx = Math.max(0, this.queueIndex);
		if (
			fromAbsIndex <= curIdx ||
			toAbsIndex <= curIdx ||
			fromAbsIndex >= this.activeQueue.length ||
			toAbsIndex >= this.activeQueue.length ||
			fromAbsIndex === toAbsIndex
		) {
			return;
		}
		const userEnd = curIdx + this.userQueueCount;
		const wasUser = fromAbsIndex <= userEnd;
		const destInUser = toAbsIndex <= userEnd;

		const nextQueue = [...this.activeQueue];
		const [moved] = nextQueue.splice(fromAbsIndex, 1);
		nextQueue.splice(toAbsIndex, 0, moved);
		this.activeQueue = nextQueue;

		if (wasUser && !destInUser) {
			this.userQueueCount = Math.max(0, this.userQueueCount - 1);
		} else if (!wasUser && destInUser) {
			this.userQueueCount += 1;
		}

		this.persistSessionSnapshot();
		this.broadcastPlaybackState(false);
	}

	nextTrack() {
		if (!this.activeQueue.length) return;

		let nextIdx = this.queueIndex + 1;

		// Primary User Queue always plays next in exact FIFO order even when shuffle is active
		if (this.userQueueCount > 0 && nextIdx < this.activeQueue.length) {
			this.userQueueCount = Math.max(0, this.userQueueCount - 1);
		} else if (this.shuffleEnabled && this.activeQueue.length > 1) {
			let rand = Math.floor(Math.random() * this.activeQueue.length);
			if (rand === this.queueIndex) {
				rand = (rand + 1) % this.activeQueue.length;
			}
			nextIdx = rand;
		}

		if (nextIdx >= this.activeQueue.length) {
			if (this.repeatMode === 'all') {
				nextIdx = 0;
			} else {
				this.isPlaying = false;
				this.broadcastPlaybackState(false);
				return;
			}
		}

		const next = this.activeQueue[nextIdx];
		if (next) {
			this.playTrack(next, this.currentAlbum || undefined, this.activeQueue, nextIdx);
		}
	}

	previousTrack() {
		if (this.currentTime > 3) {
			this.seekTo(0);
			return;
		}

		if (!this.activeQueue.length) return;

		let prevIdx = this.queueIndex - 1;
		if (prevIdx < 0) {
			if (this.repeatMode === 'all') {
				prevIdx = this.activeQueue.length - 1;
			} else {
				prevIdx = 0;
			}
		}

		this.userQueueCount = 0;
		const prev = this.activeQueue[prevIdx];
		if (prev) {
			this.playTrack(prev, this.currentAlbum || undefined, this.activeQueue, prevIdx);
		}
	}

	seekTo(seconds: number) {
		const maxDur =
			this.duration ||
			(this.currentTrack?.duration_ms ? this.currentTrack.duration_ms / 1000 : 100);
		const clamped = Math.max(0, Math.min(seconds, maxDur));
		if (this.audioEl && this.localAudioEnabled) {
			try {
				this.audioEl.currentTime = clamped;
			} catch {}
		}
		this.currentTime = clamped;
		this.remoteRefPositionSec = clamped;
		this.remoteRefServerMs = this.getEstimatedServerNowMs();
		this.persistSessionSnapshot();
		this.broadcastPlaybackState(false);
		this.updateNativePlaybackState();
	}

	/**
	 * Computes human-perceived logarithmic audio gain from linear slider volume (0..1)
	 * Standard audio power taper (gamma = 2.2) provides a natural loudness transition
	 * across the entire slider range, eliminating abrupt drops.
	 */
	getEffectiveGain(): number {
		if (this.isMuted || this.volume <= 0) return 0;
		return Math.min(1, Math.max(0, Math.pow(this.volume, 2.2)));
	}

	private volumeSyncTimers = new Map<string, ReturnType<typeof setTimeout>>();

	setRemoteDeviceVolume(targetDeviceId: string, val: number) {
		const clamped = Math.max(0, Math.min(1, val));
		if (targetDeviceId === this.deviceId) {
			this.setVolume(clamped);
			return;
		}
		// Optimistically update slider in connectedDevices
		this.connectedDevices = this.connectedDevices.map((d) =>
			d.deviceId === targetDeviceId ? { ...d, volume: clamped } : d
		);

		const existing = this.volumeSyncTimers.get(targetDeviceId);
		if (existing) clearTimeout(existing);
		const timer = setTimeout(() => {
			this.volumeSyncTimers.delete(targetDeviceId);
			fetch('/api/sync', {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					action: 'set_device_volume',
					deviceId: this.deviceId,
					targetDeviceId,
					volume: clamped
				})
			}).catch(() => {});
		}, 90);
		this.volumeSyncTimers.set(targetDeviceId, timer);
	}

	setVolume(val: number, fromRemote = false) {
		const clamped = Math.max(0, Math.min(1, val));
		this.volume = clamped;
		if (this.isMuted && clamped > 0) {
			this.isMuted = false;
		}
		if (this.audioEl) {
			this.audioEl.volume = this.getEffectiveGain();
		}
		try {
			localStorage.setItem('traxvault_player_volume', clamped.toString());
		} catch {}

		// Update own volume in connectedDevices & sync to server (debounced) so remote devices see it
		if (!fromRemote && this.syncConnected) {
			this.connectedDevices = this.connectedDevices.map((d) =>
				d.deviceId === this.deviceId ? { ...d, volume: clamped } : d
			);
			const existing = this.volumeSyncTimers.get(this.deviceId);
			if (existing) clearTimeout(existing);
			const timer = setTimeout(() => {
				this.volumeSyncTimers.delete(this.deviceId);
				fetch('/api/sync', {
					method: 'POST',
					headers: { 'Content-Type': 'application/json' },
					body: JSON.stringify({
						action: 'set_device_volume',
						deviceId: this.deviceId,
						targetDeviceId: this.deviceId,
						volume: clamped
					})
				}).catch(() => {});
			}, 150);
			this.volumeSyncTimers.set(this.deviceId, timer);
		}
	}

	toggleMute() {
		this.isMuted = !this.isMuted;
		if (this.audioEl) {
			this.audioEl.volume = this.getEffectiveGain();
		}
	}

	toggleShuffle() {
		this.shuffleEnabled = !this.shuffleEnabled;
		try {
			localStorage.setItem('traxvault_player_shuffle', this.shuffleEnabled.toString());
		} catch {}
		this.broadcastPlaybackState(false);
	}

	toggleRepeat() {
		if (this.repeatMode === 'off') {
			this.repeatMode = 'all';
		} else if (this.repeatMode === 'all') {
			this.repeatMode = 'one';
		} else {
			this.repeatMode = 'off';
		}
		try {
			localStorage.setItem('traxvault_player_repeat', this.repeatMode);
		} catch {}
		this.broadcastPlaybackState(false);
	}

	stop() {
		if (this.audioEl) {
			this.audioEl.pause();
			this.audioEl.currentTime = 0;
			this.audioEl.src = '';
		}
		this.loadedAudioTrackId = null;
		this.currentTrack = null;
		this.isPlaying = false;
		this.currentTime = 0;
		this.duration = 0;
		this.remoteRefPositionSec = 0;
		this.updatePlaybackState('none');
		try {
			localStorage.removeItem('traxvault_last_session');
		} catch {}
		if (typeof navigator !== 'undefined' && 'mediaSession' in navigator) {
			try {
				navigator.mediaSession.metadata = null;
			} catch {}
		}
		if (typeof document !== 'undefined') {
			document.title = 'Trax Vault - Music Quality & Lyrics Tracker';
		}
		this.broadcastPlaybackState(false);
	}
}

export const player = new GlobalPlayer();
