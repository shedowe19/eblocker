/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import { IDLE_TIMES } from '../constants/idleTimes';

export interface EventTargetLike {
    addEventListener(type: string, listener: EventListener, options?: AddEventListenerOptions | boolean): void;
    removeEventListener(type: string, listener: EventListener, options?: AddEventListenerOptions | boolean): void;
}

export interface IdleWatcherOptions {
    idleSeconds?: number;
    timeoutSeconds?: number;
    keepAliveSeconds?: number;
    events?: readonly string[];
    target?: EventTargetLike;
    onIdleStart?: () => void;
    onIdleEnd?: () => void;
    onTimeout?: () => void;
    onKeepalive?: () => void;
}

export class IdleWatcher {
    private readonly idleSeconds: number;
    private readonly timeoutSeconds: number;
    private readonly keepAliveSeconds: number;
    private readonly events: readonly string[];
    private readonly target: EventTargetLike | undefined;
    private readonly options: IdleWatcherOptions;
    private runningFlag = false;
    private idle = false;
    private timedOut = false;
    private idleTimer: ReturnType<typeof setTimeout> | undefined;
    private timeoutTimer: ReturnType<typeof setTimeout> | undefined;
    private keepAliveTimer: ReturnType<typeof setInterval> | undefined;
    private listenersAttached = false;

    private readonly onActivity = (): void => {
        if (!this.runningFlag) {
            return;
        }
        if (this.idle) {
            if (this.timeoutTimer !== undefined) {
                clearTimeout(this.timeoutTimer);
                this.timeoutTimer = undefined;
            }
            this.idle = false;
            if (this.options.onIdleEnd) {
                this.options.onIdleEnd();
            }
            this.scheduleIdle();
        } else {
            if (this.timedOut) {
                this.timedOut = false;
                if (this.options.onIdleEnd) {
                    this.options.onIdleEnd();
                }
            }
            this.scheduleIdle();
        }
    };

    constructor(options: IdleWatcherOptions = {}) {
        this.options = options;
        this.idleSeconds = options.idleSeconds !== undefined ? options.idleSeconds : IDLE_TIMES.IDLE;
        this.timeoutSeconds = options.timeoutSeconds !== undefined ? options.timeoutSeconds : IDLE_TIMES.TIMEOUT;
        this.keepAliveSeconds = options.keepAliveSeconds !== undefined ? options.keepAliveSeconds : IDLE_TIMES.KEEP_ALIVE;
        this.events = options.events || IDLE_TIMES.EVENTS;
        this.target = options.target || (typeof window !== 'undefined' ? window : undefined);
    }

    isRunning(): boolean {
        return this.runningFlag;
    }

    start(): void {
        if (this.runningFlag) {
            return;
        }
        this.runningFlag = true;
        this.idle = false;
        this.timedOut = false;
        this.attachListeners();
        this.keepAliveTimer = setInterval(() => {
            if (this.options.onKeepalive) {
                this.options.onKeepalive();
            }
        }, this.keepAliveSeconds * 1000);
        this.scheduleIdle();
    }

    stop(): void {
        this.runningFlag = false;
        this.idle = false;
        this.timedOut = false;
        if (this.idleTimer !== undefined) {
            clearTimeout(this.idleTimer);
            this.idleTimer = undefined;
        }
        if (this.timeoutTimer !== undefined) {
            clearTimeout(this.timeoutTimer);
            this.timeoutTimer = undefined;
        }
        if (this.keepAliveTimer !== undefined) {
            clearInterval(this.keepAliveTimer);
            this.keepAliveTimer = undefined;
        }
        this.detachListeners();
    }

    reset(): void {
        if (!this.runningFlag) {
            return;
        }
        if (this.idle) {
            if (this.timeoutTimer !== undefined) {
                clearTimeout(this.timeoutTimer);
                this.timeoutTimer = undefined;
            }
            this.idle = false;
            if (this.options.onIdleEnd) {
                this.options.onIdleEnd();
            }
        }
        this.timedOut = false;
        this.scheduleIdle();
    }

    private scheduleIdle(): void {
        if (this.idleTimer !== undefined) {
            clearTimeout(this.idleTimer);
        }
        this.idleTimer = setTimeout(() => {
            this.idleTimer = undefined;
            this.idle = true;
            if (this.options.onIdleStart) {
                this.options.onIdleStart();
            }
            this.timeoutTimer = setTimeout(() => {
                this.timeoutTimer = undefined;
                this.idle = false;
                this.timedOut = true;
                if (this.options.onTimeout) {
                    this.options.onTimeout();
                }
            }, this.timeoutSeconds * 1000);
        }, this.idleSeconds * 1000);
    }

    private attachListeners(): void {
        if (!this.target || this.listenersAttached) {
            return;
        }
        this.events.forEach((eventName) => {
            this.target!.addEventListener(eventName, this.onActivity, { passive: true });
        });
        this.listenersAttached = true;
    }

    private detachListeners(): void {
        if (!this.target || !this.listenersAttached) {
            return;
        }
        this.events.forEach((eventName) => {
            this.target!.removeEventListener(eventName, this.onActivity);
        });
        this.listenersAttached = false;
    }
}
