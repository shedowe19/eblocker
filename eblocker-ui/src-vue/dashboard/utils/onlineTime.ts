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
import type {
    Contingent,
    ContingentView,
    ContingentsResult,
    DailyTime,
    HourMinuteDuration,
    LocalTimestamp,
    RemainingOnlineTime,
    UsageAccount
} from '../types';
import { getHourMinuteDurationFromMinutes, getHourMinuteDurationFromSeconds } from './format';

export function computeDailyTime(onlineTime: UsageAccount): DailyTime {
    const totalTime = typeof onlineTime.maxUsageTime === 'number' ? onlineTime.maxUsageTime : 0;
    let remainingTime = totalTime - (typeof onlineTime.usedTime === 'number' ? onlineTime.usedTime : 0);
    if (remainingTime < 0) {
        remainingTime = 0;
    }
    return {
        times: {
            total: totalTime,
            remaining: remainingTime
        },
        usage: {
            online: onlineTime.active === true,
            isDailyTimeLeft: onlineTime.allowed === true
        }
    };
}

export function computeRemainingOnlineTime(timeTuple: { total: number; remaining: number }): RemainingOnlineTime {
    const totalTimeSeconds = timeTuple.total;
    const remainingTimeSeconds = timeTuple.remaining;
    const usedTimeSeconds = totalTimeSeconds - remainingTimeSeconds;
    const totalTimeTuple = getHourMinuteDurationFromSeconds(totalTimeSeconds, false);
    const remainingTimeTuple = getHourMinuteDurationFromSeconds(remainingTimeSeconds, false);
    const usedTimeTuple = getHourMinuteDurationFromSeconds(usedTimeSeconds, true);
    let percentageUsed: number;
    if (totalTimeSeconds > 0) {
        percentageUsed = 100 - Math.floor(remainingTimeSeconds / totalTimeSeconds * 100);
    } else {
        percentageUsed = 100;
    }
    return {
        totalTimeSeconds,
        remainingTimeSeconds,
        totalTime: totalTimeTuple,
        remainingTime: remainingTimeTuple,
        usedTime: usedTimeTuple,
        percentageUsed
    };
}

function isSameDay(timestamp: LocalTimestamp, contingent: Contingent): boolean {
    return timestamp.dayOfWeek === contingent.onDay;
}

function isWeekday(timestamp: LocalTimestamp, contingent: Contingent): boolean {
    return timestamp.dayOfWeek <= 5 && contingent.onDay === 8;
}

function isWeekend(timestamp: LocalTimestamp, contingent: Contingent): boolean {
    return timestamp.dayOfWeek >= 6 && contingent.onDay === 9;
}

export function isContingentOnCurrentDay(timestamp: LocalTimestamp, contingent: Contingent): boolean {
    return isSameDay(timestamp, contingent) ||
        isWeekday(timestamp, contingent) ||
        isWeekend(timestamp, contingent);
}

export function isCurrentContingent(timestamp: LocalTimestamp, contingent: Contingent): boolean {
    const minutes = timestamp.hour * 60 + timestamp.minute;
    return isContingentOnCurrentDay(timestamp, contingent) &&
        contingent.fromMinutes <= minutes && contingent.tillMinutes >= minutes;
}

export function getLongestRemainingContingent(
    contingents: Contingent[],
    timestamp: LocalTimestamp
): number | undefined {
    let found = false;
    let endTime = 0;
    for (let i = 0; i < contingents.length; i++) {
        const contingent = contingents[i];
        if (isCurrentContingent(timestamp, contingent)) {
            found = true;
            endTime = contingent.tillMinutes > endTime ? contingent.tillMinutes : endTime;
        }
    }
    return found ? endTime : undefined;
}

export function getLongestRemainingContingentChain(
    contingents: Contingent[],
    timestamp: LocalTimestamp
): number | undefined {
    let endTime = 0;
    const current: LocalTimestamp = { ...timestamp };
    for (let iterations = 0; iterations < 1000; iterations++) {
        const newEndTime = getLongestRemainingContingent(contingents, current);
        if (newEndTime === undefined) {
            return undefined;
        }
        if (newEndTime > endTime) {
            endTime = newEndTime;
            current.hour = Math.floor(newEndTime / 60);
            current.minute = newEndTime % 60;
            continue;
        }
        return endTime;
    }
    return endTime;
}

function getWhenIsContingent(contingent: ContingentView, timestamp: LocalTimestamp): 'past' | 'present' | 'future' {
    const minutes = timestamp.hour * 60 + timestamp.minute;
    if (minutes > contingent.tillMinutes) {
        return 'past';
    }
    if (minutes < contingent.fromMinutes) {
        return 'future';
    }
    return 'present';
}

export function getContingentsOfToday(
    contingents: Contingent[] | undefined,
    timestamp: LocalTimestamp
): ContingentView[] {
    const contingentsOfToday: ContingentView[] = [];
    (contingents || []).forEach((contingent) => {
        if (isContingentOnCurrentDay(timestamp, contingent)) {
            const view: ContingentView = {
                fromMinutes: contingent.fromMinutes,
                tillMinutes: contingent.tillMinutes,
                start: getHourMinuteDurationFromMinutes(contingent.fromMinutes),
                end: getHourMinuteDurationFromMinutes(contingent.tillMinutes),
                when: 'past'
            };
            view.when = getWhenIsContingent(view, timestamp);
            contingentsOfToday.push(view);
        }
    });
    return contingentsOfToday;
}

export function hasContingentsToday(
    contingents: Contingent[] | undefined,
    timestamp: LocalTimestamp
): boolean {
    const today = getContingentsOfToday(contingents, timestamp);
    return Array.isArray(today) && today.length > 0;
}

export function getLatestEndTimeForToday(
    contingents: Contingent[] | undefined,
    timestamp: LocalTimestamp
): ContingentView | undefined {
    const today = getContingentsOfToday(contingents, timestamp);
    if (today.length > 0) {
        return today.reduce((prevLarge, currentLarge) =>
            currentLarge.tillMinutes > prevLarge.tillMinutes ? currentLarge : prevLarge);
    }
    return undefined;
}

function getPresentContingents(contingents: ContingentView[]): ContingentView[] {
    return contingents.filter((contingent) => contingent.when === 'present');
}

function getNextFuture(contingents: ContingentView[]): ContingentView | null {
    const future = contingents.filter((contingent) => contingent.when === 'future');
    const nextFuture = future.slice().sort((a, b) => a.fromMinutes - b.fromMinutes);
    return nextFuture.length > 0 ? nextFuture[0] : null;
}

export function getNextStartTimeForToday(
    contingents: Contingent[] | undefined,
    timestamp: LocalTimestamp
): ContingentView | null | undefined {
    const today = getContingentsOfToday(contingents, timestamp);
    const now = getPresentContingents(today);
    if (!Array.isArray(now) || now.length === 0) {
        return getNextFuture(today);
    }
    return now[0];
}

export function getNextContingentStartingTime(
    contingents: Contingent[],
    timestamp: LocalTimestamp
): number | undefined {
    let found = false;
    let startTime = 0;
    const minutes = timestamp.hour * 60 + timestamp.minute;
    for (let i = 0; i < contingents.length; i++) {
        const contingent = contingents[i];
        if (isContingentOnCurrentDay(timestamp, contingent) &&
            contingent.fromMinutes > minutes &&
            (!found || contingent.fromMinutes < startTime)) {
            found = true;
            startTime = contingent.fromMinutes;
        }
    }
    return found ? startTime - minutes : undefined;
}

export type ContingentDailyTime = DailyTime | RemainingOnlineTime | undefined | null;

export function isDailyTimeLeft(dailyTime: ContingentDailyTime): boolean {
    if (!dailyTime) {
        return true;
    }
    if (!('hasDailyTime' in dailyTime) || !dailyTime.hasDailyTime) {
        return true;
    }
    return typeof dailyTime.times.remaining === 'number' && dailyTime.times.remaining > 0;
}

export function getShortestRemainingTimeMinutes(
    remainingTimeMinutes: number,
    remainingMinutesDailyUsage: number
): number {
    if (remainingTimeMinutes < Math.floor(remainingMinutesDailyUsage)) {
        return remainingTimeMinutes;
    }
    return Math.floor(remainingMinutesDailyUsage);
}

export function computeRemainingContingents(
    contingents: Contingent[] | undefined,
    timestamp: LocalTimestamp,
    dailyTime: ContingentDailyTime
): ContingentsResult {
    const result: ContingentsResult = {
        inContingent: false,
        nextContingentThisDay: false,
        contingentEndsInMinutes: undefined,
        contingentEndsInHours: undefined,
        nextContingentInMinutes: undefined,
        nextContingentInHours: undefined,
        contingents: []
    };
    const list = contingents || [];
    result.contingents = getContingentsOfToday(list, timestamp);
    const contingentEndTime = getLongestRemainingContingentChain(list, timestamp);
    if (contingentEndTime !== undefined && isDailyTimeLeft(dailyTime)) {
        result.inContingent = true;
        let contingentRemainingTime = contingentEndTime - (timestamp.hour * 60 + timestamp.minute);
        let remainingMinutesDailyUsage = 0;
        if (dailyTime && 'times' in dailyTime && dailyTime.times &&
            typeof dailyTime.times.remaining === 'number') {
            remainingMinutesDailyUsage = dailyTime.times.remaining / 60;
        }
        contingentRemainingTime = getShortestRemainingTimeMinutes(contingentRemainingTime, remainingMinutesDailyUsage);
        const contingentEndsIn: HourMinuteDuration = getHourMinuteDurationFromMinutes(contingentRemainingTime);
        result.contingentEndsInMinutes = contingentEndsIn.minutes;
        result.contingentEndsInHours = contingentEndsIn.hours;
        return result;
    }
    const nextContingentRemainingTime = getNextContingentStartingTime(list, timestamp);
    if (nextContingentRemainingTime !== undefined && isDailyTimeLeft(dailyTime)) {
        result.nextContingentThisDay = true;
        const nextContingentIn = getHourMinuteDurationFromMinutes(nextContingentRemainingTime);
        result.nextContingentInMinutes = nextContingentIn.minutes;
        result.nextContingentInHours = nextContingentIn.hours;
        return result;
    }
    return result;
}

export function isOnline(dailyTime: DailyTime | undefined | null): boolean {
    if (!dailyTime) {
        return true;
    }
    const hasDailyTime = dailyTime.hasDailyTime;
    return !hasDailyTime || (hasDailyTime && dailyTime.usage.online);
}

export function isInContingent(contingents: {
    hasContingent?: boolean;
    statusDisplay?: ContingentsResult;
} | undefined | null): boolean {
    if (!contingents || !contingents.statusDisplay) {
        return true;
    }
    const hasContingent = contingents.hasContingent;
    return !hasContingent || (hasContingent && contingents.statusDisplay.inContingent);
}
