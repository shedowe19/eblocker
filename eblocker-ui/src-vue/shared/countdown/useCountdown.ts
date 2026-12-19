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
import { onBeforeUnmount, ref, type Ref } from 'vue';

export const AUTO_CLOSE_SECONDS = 15;

export interface CountdownHandle {
    seconds: Ref<number>;
    stop(): void;
}

export function createCountdown(initialSeconds: number, onExpire: () => void): CountdownHandle {
    const seconds = ref(initialSeconds);
    let timer: ReturnType<typeof setInterval> | undefined;
    const stop = (): void => {
        if (timer !== undefined) {
            clearInterval(timer);
            timer = undefined;
        }
    };
    timer = setInterval(() => {
        seconds.value -= 1;
        if (seconds.value <= 0) {
            stop();
            onExpire();
        }
    }, 1000);
    return { seconds, stop };
}

export function useCountdown(onExpire: () => void, initialSeconds: number = AUTO_CLOSE_SECONDS): {
    seconds: Ref<number>;
    start(): void;
    stop(): void;
} {
    const seconds = ref(initialSeconds);
    let timer: ReturnType<typeof setInterval> | undefined;
    const stop = (): void => {
        if (timer !== undefined) {
            clearInterval(timer);
            timer = undefined;
        }
    };
    const start = (): void => {
        stop();
        seconds.value = initialSeconds;
        timer = setInterval(() => {
            seconds.value -= 1;
            if (seconds.value <= 0) {
                stop();
                onExpire();
            }
        }, 1000);
    };
    onBeforeUnmount(stop);
    return { seconds, start, stop };
}
