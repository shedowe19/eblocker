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
import { afterEach, describe, expect, it, vi } from 'vitest';
import { IDLE_TIMES } from '../shared/constants/idleTimes';
import { IdleWatcher } from '../shared/idle/IdleWatcher';
import { AUTO_CLOSE_SECONDS, createCountdown } from '../shared/countdown/useCountdown';

describe('IDLE_TIMES constants', () => {
    it('matches the shared AngularJS idle configuration', () => {
        expect(IDLE_TIMES.TIMEOUT).toBe(30);
        expect(IDLE_TIMES.IDLE).toBe(1200);
        expect(IDLE_TIMES.KEEP_ALIVE).toBe(300);
        expect(IDLE_TIMES.EVENTS).toEqual([
            'keydown',
            'DOMMouseScroll',
            'mousewheel',
            'mousedown',
            'touchstart'
        ]);
    });
});

describe('IdleWatcher', () => {
    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('emits idle start and timeout after the configured intervals', () => {
        vi.useFakeTimers();
        const onIdleStart = vi.fn();
        const onTimeout = vi.fn();
        const watcher = new IdleWatcher({
            idleSeconds: 5,
            timeoutSeconds: 2,
            keepAliveSeconds: 100,
            onIdleStart,
            onTimeout
        });
        watcher.start();
        expect(watcher.isRunning()).toBe(true);
        vi.advanceTimersByTime(4999);
        expect(onIdleStart).not.toHaveBeenCalled();
        vi.advanceTimersByTime(1);
        expect(onIdleStart).toHaveBeenCalledTimes(1);
        expect(onTimeout).not.toHaveBeenCalled();
        vi.advanceTimersByTime(1999);
        expect(onTimeout).not.toHaveBeenCalled();
        vi.advanceTimersByTime(1);
        expect(onTimeout).toHaveBeenCalledTimes(1);
        watcher.stop();
        expect(watcher.isRunning()).toBe(false);
    });

    it('sends keepalive pings and resets idle on user activity', () => {
        vi.useFakeTimers();
        const onKeepalive = vi.fn();
        const onIdleStart = vi.fn();
        const onTimeout = vi.fn();
        const watcher = new IdleWatcher({
            idleSeconds: 10,
            timeoutSeconds: 3,
            keepAliveSeconds: 4,
            onKeepalive,
            onIdleStart,
            onTimeout
        });
        watcher.start();
        vi.advanceTimersByTime(4000);
        expect(onKeepalive).toHaveBeenCalledTimes(1);
        vi.advanceTimersByTime(5000);
        expect(onIdleStart).not.toHaveBeenCalled();
        window.dispatchEvent(new Event('mousedown'));
        vi.advanceTimersByTime(9999);
        expect(onIdleStart).not.toHaveBeenCalled();
        vi.advanceTimersByTime(1);
        expect(onIdleStart).toHaveBeenCalledTimes(1);
        vi.advanceTimersByTime(3000);
        expect(onTimeout).toHaveBeenCalledTimes(1);
        watcher.stop();
    });

    it('cancels the timeout countdown when the user becomes active again', () => {
        vi.useFakeTimers();
        const onIdleStart = vi.fn();
        const onIdleEnd = vi.fn();
        const onTimeout = vi.fn();
        const watcher = new IdleWatcher({
            idleSeconds: 5,
            timeoutSeconds: 3,
            keepAliveSeconds: 100,
            onIdleStart,
            onIdleEnd,
            onTimeout
        });
        watcher.start();
        vi.advanceTimersByTime(5000);
        expect(onIdleStart).toHaveBeenCalledTimes(1);
        vi.advanceTimersByTime(1000);
        window.dispatchEvent(new Event('keydown'));
        expect(onIdleEnd).toHaveBeenCalledTimes(1);
        vi.advanceTimersByTime(3000);
        expect(onTimeout).not.toHaveBeenCalled();
        watcher.stop();
    });

    it('stops timers and listeners cleanly', () => {
        vi.useFakeTimers();
        const onTimeout = vi.fn();
        const onKeepalive = vi.fn();
        const watcher = new IdleWatcher({
            idleSeconds: 2,
            timeoutSeconds: 1,
            keepAliveSeconds: 2,
            onTimeout,
            onKeepalive
        });
        watcher.start();
        watcher.stop();
        vi.advanceTimersByTime(10000);
        expect(onTimeout).not.toHaveBeenCalled();
        expect(onKeepalive).not.toHaveBeenCalled();
    });
});

describe('countdown', () => {
    afterEach(() => {
        vi.useRealTimers();
    });

    it('counts down from 15 seconds and invokes the expiry callback', () => {
        vi.useFakeTimers();
        expect(AUTO_CLOSE_SECONDS).toBe(15);
        const onExpire = vi.fn();
        const countdown = createCountdown(15, onExpire);
        expect(countdown.seconds.value).toBe(15);
        vi.advanceTimersByTime(14000);
        expect(countdown.seconds.value).toBe(1);
        expect(onExpire).not.toHaveBeenCalled();
        vi.advanceTimersByTime(1000);
        expect(countdown.seconds.value).toBe(0);
        expect(onExpire).toHaveBeenCalledTimes(1);
        vi.advanceTimersByTime(5000);
        expect(onExpire).toHaveBeenCalledTimes(1);
    });

    it('stops the countdown on request', () => {
        vi.useFakeTimers();
        const onExpire = vi.fn();
        const countdown = createCountdown(15, onExpire);
        vi.advanceTimersByTime(3000);
        countdown.stop();
        vi.advanceTimersByTime(20000);
        expect(countdown.seconds.value).toBe(12);
        expect(onExpire).not.toHaveBeenCalled();
    });
});
