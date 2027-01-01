import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount } from '@vue/test-utils';
import { nextTick } from 'vue';
import UndoToast from '../settings/components/UndoToast.vue';
import ActionMenu from '../settings/components/ActionMenu.vue';

describe('UndoToast and ActionMenu components', () => {
    beforeEach(() => {
        vi.useFakeTimers();
    });

    afterEach(() => {
        vi.useRealTimers();
        document.body.innerHTML = '';
    });

    it('auto-dismisses the undo toast after about 8 seconds without stealing focus and emits action', async () => {
        const outside = document.createElement('button');
        document.body.appendChild(outside);
        outside.focus();
        const wrapper = mount(UndoToast, {
            props: {
                toast: { id: 1, message: 'Saved', actionLabel: 'Undo' }
            },
            attachTo: document.body
        });
        const toast = wrapper.get('[data-undo-toast]');
        expect(toast.attributes('role')).toBe('status');
        expect(toast.attributes('aria-live')).toBe('polite');
        expect(toast.text()).toContain('Saved');
        expect(toast.text()).toContain('Undo');
        expect(document.activeElement).toBe(outside);
        await toast.get('.settings-undo-toast-action').trigger('click');
        expect(wrapper.emitted('action')).toHaveLength(1);

        vi.advanceTimersByTime(7999);
        expect(wrapper.emitted('dismiss')).toBeUndefined();
        vi.advanceTimersByTime(1);
        expect(wrapper.emitted('dismiss')).toHaveLength(1);

        await wrapper.setProps({ toast: { id: 2, message: 'Saved again' } });
        vi.advanceTimersByTime(4000);
        await wrapper.setProps({ toast: { id: 3, message: 'Latest' } });
        vi.advanceTimersByTime(7999);
        expect(wrapper.emitted('dismiss')).toHaveLength(1);
        vi.advanceTimersByTime(1);
        expect(wrapper.emitted('dismiss')).toHaveLength(2);

        await wrapper.setProps({ toast: null });
        expect(wrapper.find('[data-undo-toast]').exists()).toBe(false);
        wrapper.unmount();
    });

    it('opens the action menu with keyboard support, closes on Escape and outside click and returns focus', async () => {
        const wrapper = mount(ActionMenu, {
            props: {
                label: 'Actions',
                menuId: 'test-menu',
                ariaLabel: 'Actions for api.example-app.com',
                items: [
                    { id: 'TEST', label: 'Test once' },
                    { id: 'EXACT', label: 'Exact domain only' },
                    { id: 'HIDE', label: 'Hide', disabled: true }
                ]
            },
            attachTo: document.body
        });
        const trigger = wrapper.get('.settings-action-menu-trigger');
        expect(trigger.attributes('aria-haspopup')).toBe('menu');
        expect(trigger.attributes('aria-expanded')).toBe('false');
        expect(trigger.attributes('aria-controls')).toBe('test-menu');
        expect(trigger.attributes('aria-label')).toBe('Actions for api.example-app.com');
        expect(wrapper.find('[role="menu"]').exists()).toBe(false);

        await trigger.trigger('click');
        await nextTick();
        expect(trigger.attributes('aria-expanded')).toBe('true');
        expect(document.activeElement?.textContent?.trim()).toBe('Test once');
        const menu = wrapper.get('#test-menu');
        expect(menu.attributes('role')).toBe('menu');
        expect(menu.attributes('aria-label')).toBe('Actions for api.example-app.com');
        expect(menu.findAll('[role="menuitem"]')).toHaveLength(3);
        expect(menu.findAll('[role="menuitem"]')[2].attributes('disabled')).toBeDefined();

        // disabled item does not emit
        await menu.findAll('[role="menuitem"]')[2].trigger('click');
        expect(wrapper.emitted('select')).toBeUndefined();

        const enabledItems = menu.findAll('[role="menuitem"]:not([disabled])');
        await enabledItems[1].trigger('click');
        expect(wrapper.emitted('select')).toEqual([['EXACT']]);
        expect(trigger.attributes('aria-expanded')).toBe('false');

        // keyboard open with ArrowDown focuses first item; arrow navigation and Escape restore focus
        await trigger.trigger('keydown', { key: 'ArrowDown' });
        await nextTick();
        expect(trigger.attributes('aria-expanded')).toBe('true');
        expect(document.activeElement?.textContent?.trim()).toBe('Test once');
        await menu.trigger('keydown', { key: 'ArrowDown' });
        expect(document.activeElement?.textContent?.trim()).toBe('Exact domain only');
        await menu.trigger('keydown', { key: 'ArrowUp' });
        expect(document.activeElement?.textContent?.trim()).toBe('Test once');
        await menu.trigger('keydown', { key: 'End' });
        expect(document.activeElement?.textContent?.trim()).toBe('Exact domain only');
        await menu.trigger('keydown', { key: 'Escape' });
        await nextTick();
        expect(trigger.attributes('aria-expanded')).toBe('false');
        expect(document.activeElement).toBe(trigger.element);

        // outside click closes
        await trigger.trigger('click');
        expect(trigger.attributes('aria-expanded')).toBe('true');
        document.body.click();
        await nextTick();
        expect(trigger.attributes('aria-expanded')).toBe('false');

        // Tab from the trigger while open closes the menu; focusout to outside closes it too
        await trigger.trigger('click');
        await nextTick();
        expect(trigger.attributes('aria-expanded')).toBe('true');
        await trigger.trigger('keydown', { key: 'Tab' });
        await nextTick();
        expect(trigger.attributes('aria-expanded')).toBe('false');
        await trigger.trigger('click');
        await nextTick();
        expect(trigger.attributes('aria-expanded')).toBe('true');
        const outsideButton = document.createElement('button');
        document.body.appendChild(outsideButton);
        outsideButton.focus();
        await nextTick();
        expect(trigger.attributes('aria-expanded')).toBe('false');

        // disabled trigger cannot open
        await wrapper.setProps({ disabled: true });
        await trigger.trigger('click');
        expect(trigger.attributes('aria-expanded')).toBe('false');
        wrapper.unmount();
    });
});
