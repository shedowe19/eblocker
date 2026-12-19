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

export interface PrintSection {
    heading?: string;
    paragraphs?: string[];
    table?: { headers: string[]; rows: string[][] };
}

/*
 * Opens a new window with printable content built exclusively via DOM APIs.
 * No HTML strings are interpolated, so untrusted text is always rendered as
 * text content.
 */
export function openPrintWindow(title: string, sections: PrintSection[]): boolean {
    if (typeof window === 'undefined') {
        return false;
    }
    const printWindow = window.open('', '_blank');
    if (!printWindow || !printWindow.document) {
        return false;
    }
    const doc = printWindow.document;
    doc.open();
    doc.close();
    doc.title = title;
    const style = doc.createElement('style');
    style.textContent = 'body{font-family:Helvetica,Arial,sans-serif;padding:24px;color:#000;} h1{font-size:22px;} h2{font-size:18px;margin-top:20px;} p{white-space:pre-wrap;line-height:1.4;} table{border-collapse:collapse;width:100%;} th,td{border:1px solid #999;padding:6px;text-align:left;}';
    doc.head.appendChild(style);
    const h1 = doc.createElement('h1');
    h1.textContent = title;
    doc.body.appendChild(h1);
    sections.forEach((section) => {
        if (section.heading) {
            const h2 = doc.createElement('h2');
            h2.textContent = section.heading;
            doc.body.appendChild(h2);
        }
        (section.paragraphs || []).forEach((text) => {
            const p = doc.createElement('p');
            p.textContent = text;
            doc.body.appendChild(p);
        });
        if (section.table) {
            const table = doc.createElement('table');
            const thead = doc.createElement('thead');
            const headerRow = doc.createElement('tr');
            section.table.headers.forEach((header) => {
                const th = doc.createElement('th');
                th.textContent = header;
                headerRow.appendChild(th);
            });
            thead.appendChild(headerRow);
            table.appendChild(thead);
            const tbody = doc.createElement('tbody');
            section.table.rows.forEach((row) => {
                const tr = doc.createElement('tr');
                row.forEach((value) => {
                    const td = doc.createElement('td');
                    td.textContent = value;
                    tr.appendChild(td);
                });
                tbody.appendChild(tr);
            });
            table.appendChild(tbody);
            doc.body.appendChild(table);
        }
    });
    printWindow.focus();
    try {
        printWindow.print();
    } catch (e) {
        // Printing may be blocked in some browsers; the window remains readable.
    }
    return true;
}
