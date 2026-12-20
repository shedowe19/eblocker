<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script lang="ts">
import { defineComponent, h, type VNode, type VNodeChild } from 'vue';

/*
 * Safe rich-text renderer: parses a limited subset of formatting tags into
 * Vue VNodes (never uses v-html / innerHTML). Active content and unsafe links
 * are discarded; links always get rel="noopener noreferrer".
 */
const ALLOWED_TAGS = new Set([
    'B', 'STRONG', 'I', 'EM', 'BR', 'P', 'SPAN', 'DIV', 'OL', 'UL', 'LI', 'A'
]);

function isSafeHref(href: string): boolean {
    const trimmed = href.trim();
    return /^(https?:\/\/|mailto:|\/|#)/i.test(trimmed);
}

function convertNodes(nodes: NodeListOf<ChildNode> | ChildNode[]): VNodeChild[] {
    const result: VNodeChild[] = [];
    Array.from(nodes).forEach((node) => {
        const converted = convertNode(node);
        if (converted !== null) {
            if (Array.isArray(converted)) {
                converted.forEach((child) => result.push(child));
            } else {
                result.push(converted);
            }
        }
    });
    return result;
}

function convertNode(node: Node): VNodeChild | VNodeChild[] | null {
    if (node.nodeType === 3) {
        return node.textContent || '';
    }
    if (node.nodeType !== 1) {
        return null;
    }
    const element = node as Element;
    const tag = element.tagName.toUpperCase();
    if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'IMG' || tag === 'IFRAME' || tag === 'OBJECT') {
        return null;
    }
    const children = convertNodes(element.childNodes);
    if (!ALLOWED_TAGS.has(tag)) {
        return children;
    }
    if (tag === 'A') {
        const href = element.getAttribute('href') || '';
        if (!isSafeHref(href)) {
            return children;
        }
        if (href.trim().startsWith('#')) {
            return h('a', { href }, children);
        }
        return h('a', {
            href,
            target: '_blank',
            rel: 'noopener noreferrer'
        }, children);
    }
    const props: Record<string, unknown> = {};
    if (tag === 'OL' || tag === 'UL') {
        const start = element.getAttribute('start');
        if (start && /^\d+$/.test(start)) {
            props.start = Number(start);
        }
    }
    return h(tag.toLowerCase(), props, children);
}

function parseRichText(text: string): VNodeChild[] {
    if (!text) {
        return [];
    }
    const hasMarkup = /[<&]/.test(text);
    if (!hasMarkup || typeof DOMParser === 'undefined') {
        return [text];
    }
    try {
        const doc = new DOMParser().parseFromString(text, 'text/html');
        return convertNodes(doc.body.childNodes);
    } catch (e) {
        return [text];
    }
}

export default defineComponent({
    name: 'SafeRichText',
    props: {
        text: {
            type: String,
            default: ''
        },
        tag: {
            type: String,
            default: 'span'
        }
    },
    setup(props) {
        return (): VNode => h(props.tag, parseRichText(props.text || ''));
    }
});
</script>
