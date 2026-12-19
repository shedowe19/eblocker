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
import type { AccessContingent, DurationValue, EffectiveUserProfile, RemainingTime, UsageAccount } from '../types';

export function durationSeconds(value: DurationValue): number {
    if (typeof value === 'number') {
        return value;
    }
    if (value && typeof value === 'object') {
        const seconds = typeof value.seconds === 'number' ? value.seconds : 0;
        const nanos = typeof value.nanos === 'number' ? value.nanos : 0;
        return seconds + nanos / 1000000000;
    }
    return 0;
}

export function withinContingent(
    contingent: AccessContingent,
    dayOfWeek: number,
    minuteOfDay: number
): boolean {
    const onDay = contingent.onDay;
    const fromMinutes = contingent.fromMinutes ?? 0;
    const tillMinutes = contingent.tillMinutes ?? 0;
    if (onDay === dayOfWeek ||
        (onDay === 8 && dayOfWeek >= 1 && dayOfWeek <= 5) ||
        (onDay === 9 && dayOfWeek >= 6 && dayOfWeek <= 7)) {
        if (fromMinutes <= minuteOfDay && minuteOfDay <= tillMinutes) {
            return true;
        }
    }
    return false;
}

export function getRemainingTime(
    dayOfWeek: number,
    minuteOfDay: number,
    userProfile: EffectiveUserProfile,
    usage: UsageAccount
): RemainingTime {
    let maxMinutes = 0;
    if (userProfile.controlmodeTime) {
        (userProfile.internetAccessContingents || []).forEach((contingent) => {
            if (withinContingent(contingent, dayOfWeek, minuteOfDay)) {
                const minutesLeft = (contingent.tillMinutes ?? 0) - minuteOfDay;
                if (minutesLeft > maxMinutes) {
                    maxMinutes = minutesLeft;
                }
            }
        });
    } else {
        maxMinutes = 24 * 60 - minuteOfDay;
    }

    if (userProfile.controlmodeMaxUsage) {
        const usageRemainingMinutes = Math.floor(
            (durationSeconds(usage.maxUsageTime) - durationSeconds(usage.usedTime)) / 60
        );
        if (usageRemainingMinutes < maxMinutes) {
            maxMinutes = usageRemainingMinutes;
        }
    }

    const hours = Math.floor(maxMinutes / 60);
    const minutes = maxMinutes % 60;
    return { hours, minutes };
}

/*
 * Legacy template chains orderBy on tillHours, fromHours, onDay. The first
 * two properties do not exist on contingents, so the visible order is a
 * stable sort by onDay.
 */
export function sortContingents(contingents: AccessContingent[] | undefined): AccessContingent[] {
    return (contingents || []).slice().sort((a, b) => (a.onDay ?? 0) - (b.onDay ?? 0));
}
