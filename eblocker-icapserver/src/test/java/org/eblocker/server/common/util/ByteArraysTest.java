/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.util;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class ByteArraysTest {

    @Test
    public void compare() {
        Assertions.assertEquals(-1, ByteArrays.compare(new byte[]{ 4, 5, 6 }, new byte[]{ 1, 2, 3, 4 }));
        Assertions.assertEquals(1, ByteArrays.compare(new byte[]{ 1, 2, 3, 4 }, new byte[]{ 4, 5, 6 }));
        Assertions.assertEquals(-1, ByteArrays.compare(new byte[]{ 3, 5, 6 }, new byte[]{ 4, 5, 6 }));
        Assertions.assertEquals(-1, ByteArrays.compare(new byte[]{ 4, 4, 6 }, new byte[]{ 4, 5, 6 }));
        Assertions.assertEquals(-1, ByteArrays.compare(new byte[]{ 4, 5, 5 }, new byte[]{ 4, 5, 6 }));
        Assertions.assertEquals(0, ByteArrays.compare(new byte[]{ 4, 5, 6 }, new byte[]{ 4, 5, 6 }));
        Assertions.assertEquals(1, ByteArrays.compare(new byte[]{ 4, 5, 7 }, new byte[]{ 4, 5, 6 }));
        Assertions.assertEquals(1, ByteArrays.compare(new byte[]{ 4, 7, 6 }, new byte[]{ 4, 5, 6 }));
        Assertions.assertEquals(1, ByteArrays.compare(new byte[]{ 5, 5, 6 }, new byte[]{ 4, 5, 6 }));
    }

    @Test
    public void compareOffset() {
        byte[] a = { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9 };
        byte[] b = { 1, 2, 3, 4, 5 };
        byte[] c = { 0, 1, 2, 3, 0, 0, 0, 0, 0, 0, 0, 1, 2, 3, 0, 0, 0, 0, 0, 0 };

        Assertions.assertEquals(-1, ByteArrays.compare(5, 0, a, b));
        Assertions.assertEquals(0, ByteArrays.compare(5, 1, a, b));
        Assertions.assertEquals(1, ByteArrays.compare(5, 2, a, b));
        Assertions.assertEquals(-1, ByteArrays.compare(5, 10, a, b));
        Assertions.assertEquals(0, ByteArrays.compare(5, 11, a, b));
        Assertions.assertEquals(1, ByteArrays.compare(5, 12, a, b));

        Assertions.assertEquals(-1, ByteArrays.compare(3, 0, c, b));
        Assertions.assertEquals(0, ByteArrays.compare(3, 1, c, b));
        Assertions.assertEquals(1, ByteArrays.compare(3, 2, c, b));
        Assertions.assertEquals(-1, ByteArrays.compare(3, 10, c, b));
        Assertions.assertEquals(0, ByteArrays.compare(3, 11, c, b));
        Assertions.assertEquals(1, ByteArrays.compare(3, 12, c, b));
    }

    @Test
    public void keys() {
        ByteArrays.Key a = new ByteArrays.Key(new byte[]{ 1, 2, 3, 4 });
        ByteArrays.Key b = new ByteArrays.Key(new byte[]{ 4, 5, 6 });
        ByteArrays.Key c = new ByteArrays.Key(new byte[]{ 7, 8, 9 });

        Assertions.assertEquals(new ByteArrays.Key(new byte[]{ 1, 2, 3, 4 }), a);
        Assertions.assertEquals(a, a);
        Assertions.assertNotEquals(a, b);
        Assertions.assertNotEquals(a, c);
        Assertions.assertEquals(new ByteArrays.Key(new byte[]{ 4, 5, 6 }), b);
        Assertions.assertEquals(b, b);
        Assertions.assertNotEquals(b, c);
        Assertions.assertEquals(new ByteArrays.Key(new byte[]{ 7, 8, 9 }), c);
        Assertions.assertEquals(c, c);

        Assertions.assertNotEquals(a.hashCode(), b.hashCode());
        Assertions.assertNotEquals(b.hashCode(), c.hashCode());
    }
}
