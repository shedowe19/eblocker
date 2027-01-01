import { afterEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import AnalysisToolbar from '../settings/components/developer/AnalysisToolbar.vue';
import type { AnalysisContext } from '../settings/services/analysisContext';
import { echo, makeStatisticsTestContext, provideSettings } from './statistics-test-helpers';

function mountToolbar(options: {
    context?: AnalysisContext;
    unsupported?: Record<string, string>;
    echo?: ReturnType<typeof echo> | null;
    view?: any;
    deviceSupported?: boolean;
    refreshing?: boolean;
    language?: 'en' | 'de';
} = {}) {
    const testCtx = makeStatisticsTestContext({ language: options.language || 'en' });
    const wrapper = mount(AnalysisToolbar, {
        props: {
            context: options.context || { range: { preset: '1h' }, compare: 'previous', unit: 'auto' },
            unsupported: options.unsupported || {},
            echo: options.echo === undefined ? echo() : options.echo,
            devices: [
                { id: 'device:1', name: 'Living Room', ips: ['192.168.1.10'] },
                { id: 'device:2', name: 'Office', ips: ['192.168.1.11'] }
            ],
            view: options.view || 'overview',
            deviceSupported: options.deviceSupported !== false,
            refreshing: options.refreshing === true
        },
        global: provideSettings(testCtx.ctx),
        attachTo: document.body
    });
    return { wrapper, ...testCtx };
}

let wrapper: VueWrapper | undefined;
afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
    document.body.innerHTML = '';
});

describe('AnalysisToolbar', () => {
    it('renders presets, comparison, unit and device controls with labels', () => {
        const mounted = mountToolbar();
        wrapper = mounted.wrapper;
        expect(wrapper.get('label[for="analysis-toolbar-range"]').text()).toBe('Time range');
        const presets = wrapper.get('#analysis-toolbar-range').findAll('option').map((option) => option.text());
        expect(presets).toEqual([
            'Last 15 minutes', 'Last 1 hour', 'Last 6 hours', 'Last 24 hours', 'Last 7 days', 'Custom range'
        ]);
        expect((wrapper.get('#analysis-toolbar-range').element as HTMLSelectElement).value).toBe('1h');
        expect(wrapper.get('#analysis-toolbar-compare').findAll('option').map((o) => o.text())).toEqual([
            'Previous period', 'Same period yesterday', 'Same period last week', 'No comparison'
        ]);
        expect((wrapper.get('#analysis-toolbar-compare').element as HTMLSelectElement).value).toBe('previous');
        expect(wrapper.get('#analysis-toolbar-unit').findAll('option').map((o) => o.text())).toEqual([
            'Auto', 'Minute', 'Hour', 'Day'
        ]);
        expect(wrapper.get('#analysis-toolbar-device').findAll('option').map((o) => o.text())).toEqual([
            'All devices', 'Living Room (192.168.1.10)', 'Office (192.168.1.11)'
        ]);
        expect(wrapper.get('#analysis-toolbar-device').attributes('disabled')).toBeUndefined();
    });

    it('emits preset, compare, unit and device updates', async () => {
        const mounted = mountToolbar();
        wrapper = mounted.wrapper;
        await wrapper.get('#analysis-toolbar-range').setValue('6h');
        expect(wrapper.emitted('update')?.[0]).toEqual([{ range: { preset: '6h' } }]);
        await wrapper.get('#analysis-toolbar-compare').setValue('sameTimeYesterday');
        expect(wrapper.emitted('update')?.[1]).toEqual([{ compare: 'sameTimeYesterday' }]);
        await wrapper.get('#analysis-toolbar-unit').setValue('hour');
        expect(wrapper.emitted('update')?.[2]).toEqual([{ unit: 'hour' }]);
        await wrapper.get('#analysis-toolbar-device').setValue('device:2');
        expect(wrapper.emitted('update')?.[3]).toEqual([{ deviceId: 'device:2' }]);
        await wrapper.get('#analysis-toolbar-device').setValue('all');
        expect(wrapper.emitted('update')?.[4]).toEqual([{ deviceId: undefined }]);
    });

    it('supports custom from/to ranges with ISO timestamps including timezone', async () => {
        const mounted = mountToolbar();
        wrapper = mounted.wrapper;
        await wrapper.get('#analysis-toolbar-range').setValue('__custom');
        await nextTick();
        const fromInput = wrapper.get('#analysis-toolbar-from');
        const toInput = wrapper.get('#analysis-toolbar-to');
        expect((fromInput.element as HTMLInputElement).value).toBe('2027-01-01T09:00:00Z');
        expect((toInput.element as HTMLInputElement).value).toBe('2027-01-01T10:00:00Z');

        await fromInput.setValue('not-a-date');
        await wrapper.get('.analysis-toolbar-apply').trigger('click');
        expect(wrapper.emitted('update')).toBeUndefined();
        expect(wrapper.get('.analysis-toolbar-error').text()).toContain('ISO format');
        expect(wrapper.find('#analysis-toolbar-custom-error').exists()).toBe(true);
        expect(fromInput.attributes('aria-describedby')).toBe('analysis-toolbar-custom-error');
        expect(toInput.attributes('aria-describedby')).toBe('analysis-toolbar-custom-error');

        await fromInput.setValue('2027-01-01T10:00:00Z');
        await toInput.setValue('2027-01-01T09:00:00Z');
        await wrapper.get('.analysis-toolbar-apply').trigger('click');
        expect(wrapper.emitted('update')).toBeUndefined();

        await fromInput.setValue('2027-01-01T08:00:00Z');
        await toInput.setValue('2027-01-01T09:30:00+01:00');
        await wrapper.get('.analysis-toolbar-apply').trigger('click');
        expect(wrapper.emitted('update')?.[0]).toEqual([{
            range: { from: '2027-01-01T08:00:00Z', to: '2027-01-01T09:30:00+01:00' }
        }]);
    });

    it('shows the envelope echo: capture start, effective window, timezone, resolution and clamp', () => {
        const mounted = mountToolbar({
            context: { range: { from: '2027-01-01T07:00:00Z', to: '2027-01-01T10:00:00Z' }, compare: 'previous', unit: 'auto' },
            echo: echo({
                from: '2027-01-01T09:00:00Z',
                to: '2027-01-01T10:00:00Z',
                captureStart: '2026-12-25T10:00:00Z',
                timezone: 'Europe/Berlin',
                bucketSeconds: 60
            })
        });
        wrapper = mounted.wrapper;
        const text = wrapper.text().replace(/\s+/g, ' ');
        expect(text).toContain('Capture from');
        expect(text).toContain('12/25/2026');
        expect(text).toContain('Time zone Europe/Berlin');
        expect(text).toContain('Effective window:');
        expect(text).toContain('Resolution minute');
        expect(text).toContain('values per minute');
        expect(text).toContain('Server-adjusted window:');
        const compareWindow = wrapper.get('[data-testid="toolbar-compare-window"]').text();
        expect(compareWindow).toContain('Comparison window:');
        expect(compareWindow).toContain('09:00');
        expect(compareWindow).toContain('10:00');
    });

    it('shows a clear comparison label when comparison is disabled or unavailable', () => {
        const disabled = mountToolbar({
            context: { range: { preset: '1h' }, compare: 'none', unit: 'auto' },
            echo: echo({ compareFrom: null, compareTo: null })
        });
        wrapper = disabled.wrapper;
        expect(wrapper.get('[data-testid="toolbar-compare-window"]').text()).toBe('No comparison selected');

        wrapper.unmount();
        const unavailable = mountToolbar({
            context: { range: { preset: '1h' }, compare: 'sameTimeYesterday', unit: 'auto' },
            echo: echo({ compareFrom: null, compareTo: null })
        });
        wrapper = unavailable.wrapper;
        expect(wrapper.get('[data-testid="toolbar-compare-window"]').text()).toBe('Comparison window: not available');
    });

    it('shows unsupported fields as not available and keeps their values visible', () => {
        const mounted = mountToolbar({
            unsupported: { preset: '30d', future: '1' },
            language: 'de'
        });
        wrapper = mounted.wrapper;
        const text = wrapper.text().replace(/\s+/g, ' ');
        expect(text).toContain('nicht verfügbar');
        expect(wrapper.find('[data-unsupported-field="preset"]').exists()).toBe(true);
        expect(wrapper.find('[data-unsupported-field="future"]').exists()).toBe(true);
        expect(text).toContain('Zeitraum: nicht verfügbar');
        expect(wrapper.get('#analysis-toolbar-range').attributes('aria-invalid')).toBe('true');
    });

    it('disables the device filter for unsupported views with tooltip and hint but keeps the selection', () => {
        const mounted = mountToolbar({
            view: 'dns',
            deviceSupported: false,
            context: { range: { preset: '1h' }, compare: 'previous', unit: 'auto', deviceId: 'device:1' }
        });
        wrapper = mounted.wrapper;
        const select = wrapper.get('#analysis-toolbar-device');
        expect(select.attributes('disabled')).toBeDefined();
        expect(select.attributes('title')).toBe('Device filter unsupported in this view');
        expect(select.attributes('aria-describedby')).toBe('analysis-toolbar-device-hint');
        expect(wrapper.get('#analysis-toolbar-device-hint').text()).toContain('not supported in this view');
        expect((select.element as HTMLSelectElement).value).toBe('device:1');
        expect(wrapper.get('#analysis-toolbar-device').text()).toContain('Living Room');
    });

    it('emits reset and refresh and disables refresh while refreshing', async () => {
        const mounted = mountToolbar({ refreshing: true });
        wrapper = mounted.wrapper;
        const refresh = wrapper.get('.analysis-toolbar-refresh');
        expect(refresh.text()).toBe('Refreshing...');
        expect(refresh.attributes('disabled')).toBeDefined();
        await wrapper.get('.analysis-toolbar-reset').trigger('click');
        expect(wrapper.emitted('reset')).toHaveLength(1);

        wrapper.unmount();
        const second = mountToolbar({ refreshing: false });
        wrapper = second.wrapper;
        await wrapper.get('.analysis-toolbar-refresh').trigger('click');
        expect(wrapper.emitted('refresh')).toHaveLength(1);
    });

    it('collapses controls into a filter sheet with focus trap and focus restore', async () => {
        const mounted = mountToolbar();
        wrapper = mounted.wrapper;
        const toggle = wrapper.get('.analysis-toolbar-filter-toggle');
        expect(toggle.attributes('aria-expanded')).toBe('false');
        expect(wrapper.get('#analysis-toolbar-controls').classes()).not.toContain('is-sheet-open');
        await toggle.trigger('click');
        await nextTick();
        expect(toggle.attributes('aria-expanded')).toBe('true');
        const controls = wrapper.get('#analysis-toolbar-controls');
        expect(controls.classes()).toContain('is-sheet-open');
        expect(wrapper.find('.analysis-toolbar-sheet-backdrop').exists()).toBe(true);
        const focusable = controls.findAll('button:not([disabled]), select:not([disabled]), input:not([disabled])');
        expect(focusable.length).toBeGreaterThan(2);
        const first = focusable[0];
        const last = focusable[focusable.length - 1];
        expect(document.activeElement).toBe(first.element);
        (last.element as HTMLElement).focus();
        await controls.trigger('keydown', { key: 'Tab' });
        expect(document.activeElement).toBe(first.element);
        (first.element as HTMLElement).focus();
        await controls.trigger('keydown', { key: 'Tab', shiftKey: true });
        expect(document.activeElement).toBe(last.element);
        await controls.trigger('keydown', { key: 'Escape' });
        await nextTick();
        await nextTick();
        expect(wrapper.get('#analysis-toolbar-controls').classes()).not.toContain('is-sheet-open');
        expect(toggle.attributes('aria-expanded')).toBe('false');
        expect(document.activeElement).toBe(toggle.element);
    });

    it('renders German labels', () => {
        const mounted = mountToolbar({ language: 'de' });
        wrapper = mounted.wrapper;
        expect(wrapper.get('label[for="analysis-toolbar-range"]').text()).toBe('Zeitraum');
        expect(wrapper.get('.analysis-toolbar-capture').text()).toContain('Erfassung ab');
        expect(wrapper.get('.analysis-toolbar-refresh').text()).toBe('Aktualisieren');
        expect(wrapper.get('.analysis-toolbar-reset').text()).toBe('Zurücksetzen');
    });
});
