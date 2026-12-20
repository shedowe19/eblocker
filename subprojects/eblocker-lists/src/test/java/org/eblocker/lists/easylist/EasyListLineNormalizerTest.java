/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.lists.easylist;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class EasyListLineNormalizerTest {

    @Test
    public void translatesOptionAliases() {
        assertEquals("||example.com^$third-party", EasyListLineNormalizer.normalize("||example.com^$3p"));
        assertEquals("||example.com^$~third-party", EasyListLineNormalizer.normalize("||example.com^$1p"));
        assertEquals("@@/assets/js/advertisement.js$~third-party", EasyListLineNormalizer.normalize("@@/assets/js/advertisement.js$~3p"));
        assertEquals("||example.com^$document", EasyListLineNormalizer.normalize("||example.com^$doc"));
        assertEquals("||example.com^$xmlhttprequest", EasyListLineNormalizer.normalize("||example.com^$xhr"));
        assertEquals("||example.com^$subdocument", EasyListLineNormalizer.normalize("||example.com^$frame"));
        assertEquals("||example.com^$stylesheet", EasyListLineNormalizer.normalize("||example.com^$css"));
        assertEquals("||example.com^$third-party", EasyListLineNormalizer.normalize("||example.com^$strict3p"));
        assertEquals("||example.com^$domain=example.org", EasyListLineNormalizer.normalize("||example.com^$from=example.org"));
    }

    @Test
    public void escapesBracesInRegexConvertedPatterns() {
        assertEquals("&subAffId=\\{SUBAFFID\\}^$script,subdocument,third-party",
                EasyListLineNormalizer.normalize("&subAffId={SUBAFFID}^$script,subdocument,3p"));
        assertEquals("/foo{2}/", EasyListLineNormalizer.normalize("/foo{2}/"));
    }

    @Test
    public void removesAllOption() {
        assertEquals("||heroagigo.com^", EasyListLineNormalizer.normalize("||heroagigo.com^$all"));
        assertEquals("||discord*.gift^$domain=~discord.gift", EasyListLineNormalizer.normalize("||discord*.gift^$all,domain=~discord.gift"));
        assertEquals("||example.com^", EasyListLineNormalizer.normalize("||example.com^$all,reason=\"malware\""));
    }

    @Test
    public void keepsSupportedOptionsAndDropsUnsupportedModifiers() {
        assertNull(EasyListLineNormalizer.normalize("||example.com^$to=other.example,script"));
        assertEquals("||example.com^$domain=example.org",
                EasyListLineNormalizer.normalize("||example.com^$important,domain=example.org"));
        assertEquals("||example.com^$document,domain=example.org",
                EasyListLineNormalizer.normalize("||example.com^$document,domain=example.org"));
        assertEquals("||example.com^$document,domain=example.org",
                EasyListLineNormalizer.normalize("||example.com^$doc,domain=example.org"));
    }

    @Test
    public void normalizesRedirectAndIgnoresMetadataOptions() {
        assertEquals("||cdn.example^$script,domain=example.org",
                EasyListLineNormalizer.normalize("||cdn.example^$redirect=noop.js,script,domain=example.org"));
        assertEquals("||example.com^$third-party",
                EasyListLineNormalizer.normalize("||example.com^$match-case,3p"));
    }

    @Test
    public void dropsUnsupportedRuleOnlyOptions() {
        assertNull(EasyListLineNormalizer.normalize("@@||exeygo.com^$generichide"));
        assertNull(EasyListLineNormalizer.normalize("@@||dozenofelites.com^$elemhide"));
        assertNull(EasyListLineNormalizer.normalize("||tn.porngo.xxx^$badfilter"));
        assertNull(EasyListLineNormalizer.normalize("||googletagmanager.com/gtag/js?id=$removeparam=gtm"));
        assertNull(EasyListLineNormalizer.normalize("||www.google.*/url?sa=*&url=$urlskip=?url,doc,1p"));
        assertNull(EasyListLineNormalizer.normalize("@@||immobilienscout24.de^$permissions=identity-credentials-get=()"));
        assertNull(EasyListLineNormalizer.normalize("@@||lewd.ninja^$csp"));
        assertNull(EasyListLineNormalizer.normalize("||example.com^$to=other.example"));
        assertNull(EasyListLineNormalizer.normalize("||example.com^$denyallow=other.example"));
        assertNull(EasyListLineNormalizer.normalize("||example.com^$header=via:/foo/"));
        assertNull(EasyListLineNormalizer.normalize("||example.com^$method=get"));
        assertNull(EasyListLineNormalizer.normalize("||example.com^$~csp=script-src 'self'"));
        assertNull(EasyListLineNormalizer.normalize("||example.com^$~domain=example.org"));
        assertNull(EasyListLineNormalizer.normalize("||example.com^$foo=bar"));
        assertNull(EasyListLineNormalizer.normalize("||example.com^$document,foo=bar"));
        assertNull(EasyListLineNormalizer.normalize("||example.com^$document,unknown"));
    }

    @Test
    public void dropsIpAddressScopedDocumentRules() {
        assertNull(EasyListLineNormalizer.normalize("*$doc,ipaddress=178.16.53.131"));
        assertNull(EasyListLineNormalizer.normalize("||com^$document,ipaddress=206.82.7.123"));
        assertNull(EasyListLineNormalizer.normalize("||web.*.top^$doc,to=top,ipaddress=206.119.188.100"));
        assertNull(EasyListLineNormalizer.normalize(
                "/^https:\\/\\/example\\.com\\/$/$script,3p,redirect=noopjs,ipaddress=/^(3[45]\\.\\d+\\.\\d+)$/"));
        assertNull(EasyListLineNormalizer.normalize("*$doc"));
        assertNull(EasyListLineNormalizer.normalize("*$document"));
    }

    @Test
    public void dropsPatternlessModifierRulesButKeepsCspRules() {
        assertNull(EasyListLineNormalizer.normalize("$script,redirect-rule=noop.js,domain=xfreehd.com"));
        assertNull(EasyListLineNormalizer.normalize("$doc,ipaddress=185.100.85.248"));
        assertNull(EasyListLineNormalizer.normalize("$removeparam=gtm"));
        assertEquals("$csp=script-src 'self',domain=example.com",
                EasyListLineNormalizer.normalize("$csp=script-src 'self',domain=example.com"));
    }

    @Test
    public void dropsEmptyAndWhitespaceLines() {
        assertNull(EasyListLineNormalizer.normalize(null));
        assertNull(EasyListLineNormalizer.normalize(""));
        assertNull(EasyListLineNormalizer.normalize("   "));
        assertNull(EasyListLineNormalizer.normalize("\t"));
    }

    @Test
    public void leavesCommentsLiteralsAndCosmeticRulesUntouched() {
        assertEquals("! ||example.com^$doc", EasyListLineNormalizer.normalize("! ||example.com^$doc"));
        assertNull(EasyListLineNormalizer.normalize("! *$strict3p,ipaddress=::,domain=~localhost"));
        assertEquals("/foo$/", EasyListLineNormalizer.normalize("/foo$/"));
        assertEquals("images.taboola.com/fetch/$pw_220%2C$ph_184/t/x.jpg",
                EasyListLineNormalizer.normalize("images.taboola.com/fetch/$pw_220%2C$ph_184/t/x.jpg"));
        assertEquals("example.com/$price", EasyListLineNormalizer.normalize("example.com/$price"));
        assertEquals("example.com##.ad-banner", EasyListLineNormalizer.normalize("example.com##.ad-banner"));
        assertEquals("example.com#$#abort-on-property-read cookieman",
                EasyListLineNormalizer.normalize("example.com#$#abort-on-property-read cookieman"));
    }

}
