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
package org.eblocker.server.common.openvpn.configuration;

import org.eblocker.server.icap.resources.ResourceHandler;
import org.eblocker.server.icap.resources.SimpleResource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
public class OpenVpnConfigurationParserTest {

    private final static String TEST_FILE_OPTIONS_GROUP = "classpath:test-data/vpn/openvpn-test.options.group";

    @Test
    public void testParsingRealConfig() throws OpenVpnConfigurationParser.ParseException {
        String config = ResourceHandler.load(new SimpleResource("classpath:test-data/vpn/Amsterdam2-256.ovpn"));

        OpenVpnConfigurationParser parser = new OpenVpnConfigurationParser(TEST_FILE_OPTIONS_GROUP);
        List<Option> options = parser.parse(config);

        Assertions.assertEquals(39, options.size());
    }

    @Test
    public void testParsing() throws OpenVpnConfigurationParser.ParseException {
        String config = ResourceHandler.load(new SimpleResource("classpath:test-data/vpn/test.ovpn"));

        OpenVpnConfigurationParser parser = new OpenVpnConfigurationParser(TEST_FILE_OPTIONS_GROUP);
        List<Option> options = parser.parse(config);

        // check option without arguments
        Option option = options.get(0);
        Assertions.assertEquals("option-no-args", option.getName());
        Assertions.assertEquals(1, option.getLineNumber());
        Assertions.assertTrue(option instanceof SimpleOption);
        Assertions.assertNull(((SimpleOption) option).getArguments());

        // check option with arguments
        option = options.get(1);
        Assertions.assertEquals("option-with-args", option.getName());
        Assertions.assertEquals(2, option.getLineNumber());
        Assertions.assertTrue(option instanceof SimpleOption);
        Assertions.assertNotNull(((SimpleOption) option).getArguments());
        Assertions.assertArrayEquals(new String[]{ "0", "1", "2", "3" }, ((SimpleOption) option).getArguments());

        // check option with tab separated arguments
        option = options.get(2);
        Assertions.assertEquals("option-with-args-tabs", option.getName());
        Assertions.assertEquals(4, option.getLineNumber());
        Assertions.assertTrue(option instanceof SimpleOption);
        Assertions.assertNotNull(((SimpleOption) option).getArguments());
        Assertions.assertArrayEquals(new String[]{ "0", "1", "2", "3" }, ((SimpleOption) option).getArguments());

        // check inline option
        option = options.get(3);
        Assertions.assertEquals("option-inline", option.getName());
        Assertions.assertEquals(5, option.getLineNumber());
        Assertions.assertTrue(option instanceof InlineOption);
        Assertions.assertNotNull(((InlineOption) option).getContent());
        Assertions.assertEquals("inline\n  content\n    with\n      indentation!\n", ((InlineOption) option).getContent());

        // check ignored option
        option = options.get(4);
        Assertions.assertEquals("option-ignored", option.getName());
        Assertions.assertEquals(11, option.getLineNumber());

        // check blacklisted option
        option = options.get(5);
        Assertions.assertEquals("option-blacklisted", option.getName());
        Assertions.assertEquals(12, option.getLineNumber());

        // check options group
        option = options.get(6);
        Assertions.assertEquals("options-group", option.getName());
        Assertions.assertEquals(13, option.getLineNumber());
        Assertions.assertTrue(option instanceof OptionsGroup);
        OptionsGroup optionsGroup = (OptionsGroup) option;
        Assertions.assertNotNull(optionsGroup.getOptions());
        Assertions.assertEquals(2, optionsGroup.getOptions().size());
        Assertions.assertEquals(14, optionsGroup.getOptions().get(0).getLineNumber());
        Assertions.assertTrue(optionsGroup.getOptions().get(0) instanceof SimpleOption);
        Assertions.assertArrayEquals(new String[]{ "group-0", "none", "first" }, ((SimpleOption) optionsGroup.getOptions().get(0)).getArguments());
        Assertions.assertEquals(15, optionsGroup.getOptions().get(1).getLineNumber());
        Assertions.assertTrue(optionsGroup.getOptions().get(1) instanceof SimpleOption);
        Assertions.assertArrayEquals(new String[]{ "group-0", "none", "last" }, ((SimpleOption) optionsGroup.getOptions().get(1)).getArguments());

        // check nested options group
        option = options.get(7);
        Assertions.assertEquals("options-group", option.getName());
        Assertions.assertEquals(17, option.getLineNumber());
        Assertions.assertTrue(option instanceof OptionsGroup);
        optionsGroup = (OptionsGroup) option;
        Assertions.assertNotNull(optionsGroup.getOptions());
        Assertions.assertEquals(3, optionsGroup.getOptions().size());
        Assertions.assertEquals(18, optionsGroup.getOptions().get(0).getLineNumber());
        Assertions.assertTrue(optionsGroup.getOptions().get(0) instanceof SimpleOption);
        Assertions.assertArrayEquals(new String[]{ "group-1", "none", "first" }, ((SimpleOption) optionsGroup.getOptions().get(0)).getArguments());
        Assertions.assertEquals(19, optionsGroup.getOptions().get(1).getLineNumber());
        Assertions.assertTrue(optionsGroup.getOptions().get(1) instanceof OptionsGroup);
        OptionsGroup nestedOptionsGroup = (OptionsGroup) optionsGroup.getOptions().get(1);
        Assertions.assertNotNull(nestedOptionsGroup.getOptions());
        Assertions.assertEquals(2, nestedOptionsGroup.getOptions().size());
        Assertions.assertEquals(20, nestedOptionsGroup.getOptions().get(0).getLineNumber());
        Assertions.assertTrue(nestedOptionsGroup.getOptions().get(0) instanceof SimpleOption);
        Assertions.assertArrayEquals(new String[]{ "group-2", "group-1", "inner" }, ((SimpleOption) nestedOptionsGroup.getOptions().get(0)).getArguments());
        Assertions.assertTrue(nestedOptionsGroup.getOptions().get(1) instanceof InlineOption);
        Assertions.assertEquals("      Inline content with\n      unbalanced group tags\n      <options-group>\n      </options-group>\n      </options-group>\n", ((InlineOption) nestedOptionsGroup.getOptions().get(1)).getContent());
        Assertions.assertEquals(29, optionsGroup.getOptions().get(2).getLineNumber());
        Assertions.assertTrue(optionsGroup.getOptions().get(2) instanceof SimpleOption);
        Assertions.assertArrayEquals(new String[]{ "group-1", "none", "last" }, ((SimpleOption) optionsGroup.getOptions().get(2)).getArguments());
    }

    @Test
    public void testParsingUnclosedInlineContent() throws OpenVpnConfigurationParser.ParseException {
        assertThrows(OpenVpnConfigurationParser.ParseException.class, () -> {
            OpenVpnConfigurationParser parser = new OpenVpnConfigurationParser(TEST_FILE_OPTIONS_GROUP);
            parser.parse("<inline-content>\n012345678\n");
        });
    }

    @Test
    public void testParsingUnclosedOptionsGroup() throws OpenVpnConfigurationParser.ParseException {
        assertThrows(OpenVpnConfigurationParser.ParseException.class, () -> {
            OpenVpnConfigurationParser parser = new OpenVpnConfigurationParser(TEST_FILE_OPTIONS_GROUP);
            parser.parse("<options-group>\noption\n");
        });
    }

    @Test
    public void testParsingUnexpectedClosingTag() throws OpenVpnConfigurationParser.ParseException {
        assertThrows(OpenVpnConfigurationParser.ParseException.class, () -> {
            OpenVpnConfigurationParser parser = new OpenVpnConfigurationParser(TEST_FILE_OPTIONS_GROUP);
            parser.parse("option\n</options-group>\n");
        });
    }

    @Test
    public void testParsingWrongClosingTag() throws OpenVpnConfigurationParser.ParseException {
        assertThrows(OpenVpnConfigurationParser.ParseException.class, () -> {
            OpenVpnConfigurationParser parser = new OpenVpnConfigurationParser(TEST_FILE_OPTIONS_GROUP);
            parser.parse("<options-group>\noption\n</foobar>\n");
        });
    }

    // EB1-2026
    @Test
    public void testParsingArguments() throws OpenVpnConfigurationParser.ParseException {
        assertOption(parseSingleOption("option"), "option");
        assertOption(parseSingleOption("option 0 1 2"), "option", "0", "1", "2");
        assertOption(parseSingleOption("option  0 1 2"), "option", "0", "1", "2");
        assertOption(parseSingleOption("option\t0\t\t1 2"), "option", "0", "1", "2");
    }

    @SuppressWarnings("unchecked")
    private <T extends Option> T parseSingleOption(String config) throws OpenVpnConfigurationParser.ParseException {
        List<Option> options = new OpenVpnConfigurationParser(TEST_FILE_OPTIONS_GROUP).parse(config);
        Assertions.assertNotNull(options);
        Assertions.assertEquals(1, options.size());
        return (T) options.get(0);
    }

    private void assertOption(SimpleOption option, String name, String... arguments) {
        Assertions.assertEquals(name, option.getName());
        if (arguments.length != 0) {
            Assertions.assertNotNull(option.getArguments());
            Assertions.assertEquals(arguments.length, option.getArguments().length);
            for (int i = 0; i < arguments.length; ++i) {
                Assertions.assertEquals(arguments[i], option.getArguments()[i]);
            }
        } else {
            Assertions.assertNull(option.getArguments());
        }
    }

}
