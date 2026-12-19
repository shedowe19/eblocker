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

export interface LicenseCell { text: string; href?: string; }
export type LicenseRow = LicenseCell[];

export const openSourceLicenseTables: Record<string, LicenseRow[]> = {
 "java": [
  [
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   }
  ],
  [
   {
    "text": "aopalliance"
   },
   {
    "text": "aopalliance",
    "href": "http://aopalliance.sourceforge.net"
   },
   {
    "text": "1.0"
   },
   {
    "text": "jar"
   },
   {
    "text": "Public Domain",
    "href": "http://aopalliance.sourceforge.net"
   }
  ],
  [
   {
    "text": "ch.mimo"
   },
   {
    "text": "netty-icap",
    "href": "http://icap.mimo.ch/"
   },
   {
    "text": "1.0.1.GA"
   },
   {
    "text": "jar"
   },
   {
    "text": "Apache License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0"
   }
  ],
  [
   {
    "text": "com.auth0"
   },
   {
    "text": "java-jwt",
    "href": "http://www.jwt.io"
   },
   {
    "text": "2.2.0"
   },
   {
    "text": "jar"
   },
   {
    "text": "The MIT License",
    "href": "http://www.opensource.org/licenses/mit-license.php"
   }
  ],
  [
   {
    "text": "com.fasterxml.jackson.core"
   },
   {
    "text": "jackson-annotations",
    "href": "http://github.com/FasterXML/jackson"
   },
   {
    "text": "2.6.6"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.fasterxml.jackson.core"
   },
   {
    "text": "jackson-core",
    "href": "https://github.com/FasterXML/jackson-core"
   },
   {
    "text": "2.6.6"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.fasterxml.jackson.core"
   },
   {
    "text": "jackson-databind",
    "href": "http://github.com/FasterXML/jackson"
   },
   {
    "text": "2.6.6"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.fasterxml.jackson.dataformat"
   },
   {
    "text": "jackson-dataformat-xml",
    "href": "http://wiki.fasterxml.com/JacksonExtensionXmlDataBinding"
   },
   {
    "text": "2.6.6"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.fasterxml.jackson.datatype"
   },
   {
    "text": "jackson-datatype-guava",
    "href": "https://github.com/FasterXML/jackson-datatype-guava"
   },
   {
    "text": "2.6.6"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.fasterxml.jackson.datatype"
   },
   {
    "text": "jackson-datatype-jsr310",
    "href": "http://wiki.fasterxml.com/JacksonModuleJSR310"
   },
   {
    "text": "2.6.6"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.fasterxml.jackson.module"
   },
   {
    "text": "jackson-module-jaxb-annotations",
    "href": "http://wiki.fasterxml.com/JacksonJAXBAnnotations"
   },
   {
    "text": "2.6.6"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.google.guava"
   },
   {
    "text": "guava",
    "href": "https://github.com/google/guava/guava"
   },
   {
    "text": "20.0"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.google.inject.extensions"
   },
   {
    "text": "guice-assistedinject",
    "href": "https://github.com/google/guice/extensions-parent/guice-assistedinject"
   },
   {
    "text": "4.0"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.google.inject.extensions"
   },
   {
    "text": "guice-multibindings",
    "href": "https://github.com/google/guice/extensions-parent/guice-multibindings"
   },
   {
    "text": "4.0"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.google.inject"
   },
   {
    "text": "guice",
    "href": "https://github.com/google/guice/guice"
   },
   {
    "text": "4.0"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.strategicgains"
   },
   {
    "text": "DateAdapterJ",
    "href": "https://github.com/tfredrich/DateAdapterJ"
   },
   {
    "text": "1.1.2"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.strategicgains"
   },
   {
    "text": "RestExpress-Common",
    "href": "https://github.com/RestExpress/RestExpress-Common"
   },
   {
    "text": "0.10.5"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.strategicgains"
   },
   {
    "text": "RestExpress",
    "href": "https://github.com/RestExpress/RestExpress"
   },
   {
    "text": "0.10.5"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.strategicgains"
   },
   {
    "text": "Syntaxe",
    "href": "https://github.com/RestExpress/Syntaxe"
   },
   {
    "text": "0.4.9"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "com.thoughtworks.xstream"
   },
   {
    "text": "xstream",
    "href": "http://codehaus.org/xstream-parent/xstream/"
   },
   {
    "text": "1.4.7"
   },
   {
    "text": "jar"
   },
   {
    "text": "BSD style",
    "href": "http://xstream.codehaus.org/license.html"
   }
  ],
  [
   {
    "text": "commons-cli"
   },
   {
    "text": "commons-cli",
    "href": "http://commons.apache.org/proper/commons-cli/"
   },
   {
    "text": "1.3.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "Apache License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "commons-codec"
   },
   {
    "text": "commons-codec",
    "href": "http://commons.apache.org/proper/commons-codec/"
   },
   {
    "text": "1.10"
   },
   {
    "text": "jar"
   },
   {
    "text": "Apache License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "commons-io"
   },
   {
    "text": "commons-io",
    "href": "http://commons.apache.org/io/"
   },
   {
    "text": "2.4"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "commons-logging"
   },
   {
    "text": "commons-logging",
    "href": "http://commons.apache.org/proper/commons-logging/"
   },
   {
    "text": "1.2"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "io.netty"
   },
   {
    "text": "netty",
    "href": "http://netty.io/"
   },
   {
    "text": "3.9.6.Final"
   },
   {
    "text": "jar"
   },
   {
    "text": "Apache License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0"
   }
  ],
  [
   {
    "text": "javax.annotation"
   },
   {
    "text": "javax.annotation-api",
    "href": "http://jcp.org/en/jsr/detail?id=250"
   },
   {
    "text": "1.2"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL + GPLv2 with classpath exception",
    "href": "https://glassfish.dev.java.net/nonav/public/CDDL+GPL.html"
   }
  ],
  [
   {
    "text": "javax.inject"
   },
   {
    "text": "javax.inject",
    "href": "http://code.google.com/p/atinject/"
   },
   {
    "text": "1"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "javax.ws.rs"
   },
   {
    "text": "javax.ws.rs-api",
    "href": "http://jax-rs-spec.java.net"
   },
   {
    "text": "2.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL 1.1",
    "href": "https://oss.oracle.com/licenses/CDDL+GPL-1.1"
   }
  ],
  [
   {
    "text": "log4j"
   },
   {
    "text": "log4j",
    "href": "http://logging.apache.org/log4j/1.2/"
   },
   {
    "text": "1.2.17"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "org.apache.commons"
   },
   {
    "text": "commons-csv",
    "href": "http://commons.apache.org/proper/commons-csv/"
   },
   {
    "text": "1.4"
   },
   {
    "text": "jar"
   },
   {
    "text": "Apache License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "org.apache.commons"
   },
   {
    "text": "commons-io",
    "href": "http://jakarta.apache.org/commons/io/"
   },
   {
    "text": "1.3.2"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "org.apache.commons"
   },
   {
    "text": "commons-lang3",
    "href": "http://commons.apache.org/proper/commons-lang/"
   },
   {
    "text": "3.4"
   },
   {
    "text": "jar"
   },
   {
    "text": "Apache License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "org.apache.commons"
   },
   {
    "text": "commons-pool2",
    "href": "http://commons.apache.org/proper/commons-pool/"
   },
   {
    "text": "2.4.2"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "org.apache.httpcomponents"
   },
   {
    "text": "httpclient",
    "href": "http://hc.apache.org/httpcomponents-client"
   },
   {
    "text": "4.5.3"
   },
   {
    "text": "jar"
   },
   {
    "text": "Apache License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "org.apache.httpcomponents"
   },
   {
    "text": "httpcore",
    "href": "http://hc.apache.org/httpcomponents-core-ga"
   },
   {
    "text": "4.4.6"
   },
   {
    "text": "jar"
   },
   {
    "text": "Apache License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "org.bouncycastle"
   },
   {
    "text": "bcpkix-jdk15on",
    "href": "http://www.bouncycastle.org/java.html"
   },
   {
    "text": "1.52"
   },
   {
    "text": "jar"
   },
   {
    "text": "Bouncy Castle Licence",
    "href": "http://www.bouncycastle.org/licence.html"
   }
  ],
  [
   {
    "text": "org.bouncycastle"
   },
   {
    "text": "bcprov-jdk15on",
    "href": "http://www.bouncycastle.org/java.html"
   },
   {
    "text": "1.52"
   },
   {
    "text": "jar"
   },
   {
    "text": "Bouncy Castle Licence",
    "href": "http://www.bouncycastle.org/licence.html"
   }
  ],
  [
   {
    "text": "org.brotli"
   },
   {
    "text": "dec",
    "href": "http://brotli.org/dec"
   },
   {
    "text": "0.1.2"
   },
   {
    "text": "jar"
   },
   {
    "text": "MIT License",
    "href": "http://www.opensource.org/licenses/mit-license.php"
   }
  ],
  [
   {
    "text": "org.codehaus.woodstox"
   },
   {
    "text": "stax2-api",
    "href": "http://wiki.fasterxml.com/WoodstoxStax2"
   },
   {
    "text": "3.1.4"
   },
   {
    "text": "jar"
   },
   {
    "text": "The BSD License",
    "href": "http://www.opensource.org/licenses/bsd-license.php"
   }
  ],
  [
   {
    "text": "org.fourthline.cling"
   },
   {
    "text": "cling-core",
    "href": "http://4thline.org/projects/cling/cling-core/"
   },
   {
    "text": "2.1.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "GNU Lesser General Public License, Version 2.1 or later",
    "href": "http://www.gnu.org/licenses/lgpl-2.1.html"
   }
  ],
  [
   {
    "text": "org.fourthline.cling"
   },
   {
    "text": "cling-support",
    "href": "http://4thline.org/projects/cling/cling-support/"
   },
   {
    "text": "2.1.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "GNU Lesser General Public License, Version 2.1 or later",
    "href": "http://www.gnu.org/licenses/lgpl-2.1.html"
   }
  ],
  [
   {
    "text": "org.glassfish.hk2.external"
   },
   {
    "text": "aopalliance-repackaged",
    "href": "https://github.com/hk2-project/hk2/external/aopalliance-repackaged"
   },
   {
    "text": "2.5.0-b42"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL + GPLv2 with classpath exception",
    "href": "https://glassfish.java.net/nonav/public/CDDL+GPL_1_1.html"
   }
  ],
  [
   {
    "text": "org.glassfish.hk2.external"
   },
   {
    "text": "javax.inject",
    "href": "https://github.com/hk2-project/hk2/external/javax.inject"
   },
   {
    "text": "2.5.0-b42"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL + GPLv2 with classpath exception",
    "href": "https://glassfish.java.net/nonav/public/CDDL+GPL_1_1.html"
   }
  ],
  [
   {
    "text": "org.glassfish.hk2"
   },
   {
    "text": "hk2-api",
    "href": "https://github.com/hk2-project/hk2/hk2-api"
   },
   {
    "text": "2.5.0-b42"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL + GPLv2 with classpath exception",
    "href": "https://glassfish.java.net/nonav/public/CDDL+GPL_1_1.html"
   }
  ],
  [
   {
    "text": "org.glassfish.hk2"
   },
   {
    "text": "hk2-locator",
    "href": "https://github.com/hk2-project/hk2/hk2-locator"
   },
   {
    "text": "2.5.0-b42"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL + GPLv2 with classpath exception",
    "href": "https://glassfish.java.net/nonav/public/CDDL+GPL_1_1.html"
   }
  ],
  [
   {
    "text": "org.glassfish.hk2"
   },
   {
    "text": "hk2-utils",
    "href": "https://github.com/hk2-project/hk2/hk2-utils"
   },
   {
    "text": "2.5.0-b42"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL + GPLv2 with classpath exception",
    "href": "https://glassfish.java.net/nonav/public/CDDL+GPL_1_1.html"
   }
  ],
  [
   {
    "text": "org.glassfish.hk2"
   },
   {
    "text": "osgi-resource-locator",
    "href": "http://glassfish.org/osgi-resource-locator/"
   },
   {
    "text": "1.0.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL + GPLv2 with classpath exception",
    "href": "https://glassfish.dev.java.net/nonav/public/CDDL+GPL.html"
   }
  ],
  [
   {
    "text": "org.glassfish.jersey.core"
   },
   {
    "text": "jersey-client",
    "href": "https://jersey.github.io/jersey-client/"
   },
   {
    "text": "2.26"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL 1.1",
    "href": "https://oss.oracle.com/licenses/CDDL+GPL-1.1"
   }
  ],
  [
   {
    "text": "org.glassfish.jersey.core"
   },
   {
    "text": "jersey-common",
    "href": "https://jersey.github.io/jersey-common/"
   },
   {
    "text": "2.26"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL 1.1",
    "href": "https://oss.oracle.com/licenses/CDDL+GPL-1.1"
   }
  ],
  [
   {
    "text": "org.glassfish.jersey.ext"
   },
   {
    "text": "jersey-entity-filtering",
    "href": "https://jersey.github.io/project/jersey-entity-filtering/"
   },
   {
    "text": "2.26"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL 1.1",
    "href": "https://oss.oracle.com/licenses/CDDL+GPL-1.1"
   }
  ],
  [
   {
    "text": "org.glassfish.jersey.inject"
   },
   {
    "text": "jersey-hk2",
    "href": "https://jersey.github.io/project/jersey-hk2/"
   },
   {
    "text": "2.26"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL 1.1",
    "href": "https://oss.oracle.com/licenses/CDDL+GPL-1.1"
   }
  ],
  [
   {
    "text": "org.glassfish.jersey.media"
   },
   {
    "text": "jersey-media-json-jackson",
    "href": "https://jersey.github.io/project/jersey-media-json-jackson/"
   },
   {
    "text": "2.26"
   },
   {
    "text": "jar"
   },
   {
    "text": "CDDL 1.1",
    "href": "https://oss.oracle.com/licenses/CDDL+GPL-1.1"
   }
  ],
  [
   {
    "text": "org.javassist"
   },
   {
    "text": "javassist",
    "href": "http://www.javassist.org/"
   },
   {
    "text": "3.21.0-GA"
   },
   {
    "text": "jar"
   },
   {
    "text": "MPL 1.1",
    "href": "http://www.mozilla.org/MPL/MPL-1.1.html"
   }
  ],
  [
   {
    "text": "org.jmdns"
   },
   {
    "text": "jmdns",
    "href": "http://jmdns.org"
   },
   {
    "text": "3.5.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "Apache License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "org.mapdb"
   },
   {
    "text": "mapdb",
    "href": "http://www.mapdb.org"
   },
   {
    "text": "1.0.9"
   },
   {
    "text": "jar"
   },
   {
    "text": "The Apache Software License, Version 2.0",
    "href": "http://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "org.owasp.encoder"
   },
   {
    "text": "encoder",
    "href": "https://www.owasp.org/index.php/OWASP_Java_Encoder_Project/encoder"
   },
   {
    "text": "1.1.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "The BSD 3-Clause License",
    "href": "http://www.opensource.org/licenses/BSD-3-Clause"
   }
  ],
  [
   {
    "text": "org.seamless"
   },
   {
    "text": "seamless-http",
    "href": "http://seamless.org/seamless-http/"
   },
   {
    "text": "1.1.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "GNU Lesser General Public License, Version 2 or later",
    "href": "http://www.gnu.org/licenses/lgpl-2.1.html"
   }
  ],
  [
   {
    "text": "org.seamless"
   },
   {
    "text": "seamless-swing",
    "href": "http://seamless.org/seamless-swing/"
   },
   {
    "text": "1.1.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "GNU Lesser General Public License, Version 2 or later",
    "href": "http://www.gnu.org/licenses/lgpl-2.1.html"
   }
  ],
  [
   {
    "text": "org.seamless"
   },
   {
    "text": "seamless-util",
    "href": "http://seamless.org/seamless-util/"
   },
   {
    "text": "1.1.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "GNU Lesser General Public License, Version 2 or later",
    "href": "http://www.gnu.org/licenses/lgpl-2.1.html"
   }
  ],
  [
   {
    "text": "org.seamless"
   },
   {
    "text": "seamless-xml",
    "href": "http://seamless.org/seamless-xml/"
   },
   {
    "text": "1.1.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "GNU Lesser General Public License, Version 2 or later",
    "href": "http://www.gnu.org/licenses/lgpl-2.1.html"
   }
  ],
  [
   {
    "text": "org.slf4j"
   },
   {
    "text": "jul-to-slf4j",
    "href": "http://www.slf4j.org"
   },
   {
    "text": "1.7.25"
   },
   {
    "text": "jar"
   },
   {
    "text": "MIT License",
    "href": "http://www.opensource.org/licenses/mit-license.php"
   }
  ],
  [
   {
    "text": "org.slf4j"
   },
   {
    "text": "slf4j-api",
    "href": "http://www.slf4j.org"
   },
   {
    "text": "1.7.12"
   },
   {
    "text": "jar"
   },
   {
    "text": "MIT License",
    "href": "http://www.opensource.org/licenses/mit-license.php"
   }
  ],
  [
   {
    "text": "org.slf4j"
   },
   {
    "text": "slf4j-log4j12",
    "href": "http://www.slf4j.org"
   },
   {
    "text": "1.7.12"
   },
   {
    "text": "jar"
   },
   {
    "text": "MIT License",
    "href": "http://www.opensource.org/licenses/mit-license.php"
   }
  ],
  [
   {
    "text": "redis.clients"
   },
   {
    "text": "jedis",
    "href": "https://github.com/xetorthio/jedis"
   },
   {
    "text": "2.9.0"
   },
   {
    "text": "jar"
   },
   {
    "text": "MIT",
    "href": "http://github.com/xetorthio/jedis/raw/master/LICENSE.txt"
   }
  ],
  [
   {
    "text": "xmlpull"
   },
   {
    "text": "xmlpull",
    "href": "http://www.xmlpull.org"
   },
   {
    "text": "1.1.3.1"
   },
   {
    "text": "jar"
   },
   {
    "text": "Public Domain",
    "href": "http://www.xmlpull.org/v1/download/unpacked/LICENSE.txt"
   }
  ],
  [
   {
    "text": "xpp3"
   },
   {
    "text": "xpp3_min",
    "href": "http://www.extreme.indiana.edu/xgws/xsoap/xpp/mxp1/"
   },
   {
    "text": "1.1.4c"
   },
   {
    "text": "jar"
   },
   {
    "text": "Indiana University Extreme! Lab Software License, vesion 1.1.1",
    "href": "http://www.extreme.indiana.edu/viewcvs/~checkout~/XPP3/java/LICENSE.txt"
   }
  ]
 ],
 "ccpp": [
  [
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   }
  ],
  [
   {
    "text": "libhiredis",
    "href": "http://github.com/redis/hiredis"
   },
   {
    "text": "0.10"
   },
   {
    "text": "Dynamically linked library"
   },
   {
    "text": "Copyright (c) 2009-2011, Salvatore Sanfilippo &lt;antirez at gmail dot com> Copyright (c) 2010-2011, Pieter Noordhuis &lt;pcnoordhuis at gmail dot com>"
   },
   {
    "text": "BSD-3",
    "href": "https://github.com/redis/hiredis/blob/v0.10.0/COPYING"
   }
  ],
  [
   {
    "text": "libnet / Debian",
    "href": "https://github.com/sam-github/libnet/tree/master/debian"
   },
   {
    "text": "1.1.6"
   },
   {
    "text": "Dynamically linked library"
   },
   {
    "text": "LIBNET 1.1 (c) 1998 - 2004 Mike D. Schiffman &lt;mike at infonexus dot com> LIBNET 1.1.3 and later (c) 2009 - 2013 Sam Roberts &lt;vieuxtech at gmail dot com>"
   },
   {
    "text": "BSD-2, BDS-3, BSD-4",
    "href": "https://github.com/sam-github/libnet/blob/libnet-1.1.6/debian/copyright"
   }
  ],
  [
   {
    "text": "libpcap",
    "href": "http://www.tcpdump.org/"
   },
   {
    "text": "1.6.2"
   },
   {
    "text": "Dynamically linked library"
   },
   {
    "text": "Copyright (C) 1993-2008 The Regents of the University of California"
   },
   {
    "text": "BSD-3",
    "href": "http://www.tcpdump.org/license.html"
   }
  ]
 ],
 "javascript": [
  [
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   }
  ]
 ],
 "ruby": [
  [
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   }
  ],
  [
   {
    "text": "async",
    "href": "https://github.com/socketry/async"
   },
   {
    "text": "1.2.2"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright, 2017, by Samuel G. D. Williams"
   },
   {
    "text": "MIT",
    "href": "https://github.com/socketry/async-dns/blob/master/README.md#license"
   }
  ],
  [
   {
    "text": "async-dns",
    "href": "https://github.com/socketry/async-dns"
   },
   {
    "text": "1.0.1"
   },
   {
    "text": "source"
   },
   {
    "text": "Copyright, 2015, by Samuel G. D. Williams."
   },
   {
    "text": "MIT",
    "href": "https://github.com/socketry/async-dns#license"
   }
  ],
  [
   {
    "text": "async-io",
    "href": "https://github.com/socketry/async-io"
   },
   {
    "text": "1.0.0"
   },
   {
    "text": "source"
   },
   {
    "text": "Copyright, 2017, by Samuel G. D. Williams"
   },
   {
    "text": "MIT",
    "href": "https://github.com/socketry/async-io#license"
   }
  ],
  [
   {
    "text": "diff-lcs",
    "href": "https://github.com/halostatue/diff-lcs"
   },
   {
    "text": "1.3"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright 2004–2013 Austin Ziegler"
   },
   {
    "text": "MIT",
    "href": "https://github.com/halostatue/diff-lcs/blob/master/License.md"
   }
  ],
  [
   {
    "text": "hitimes",
    "href": "https://github.com/copiousfreetime/hitimes"
   },
   {
    "text": "1.3.0"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright (c) 2008-2015 Jeremy Hinegardner"
   },
   {
    "text": "ISC",
    "href": "http://opensource.org/licenses/isc-license.txt"
   }
  ],
  [
   {
    "text": "hsluv",
    "href": "https://rubygems.org/gems/hsluv/versions/1.0.1"
   },
   {
    "text": "1.0.1"
   },
   {
    "text": "gem"
   },
   {
    "text": "Radu-Bogdan Croitoru, HSLuv Contributors"
   },
   {
    "text": "MIT",
    "href": "https://opensource.org/licenses/MIT"
   }
  ],
  [
   {
    "text": "nio4r",
    "href": "https://github.com/celluloid/nio4r"
   },
   {
    "text": "1.2.1"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright (c) 2011-12 Tony Arcieri"
   },
   {
    "text": "MIT",
    "href": "https://github.com/socketry/nio4r/blob/master/LICENSE.txt"
   }
  ],
  [
   {
    "text": "process-daemon",
    "href": "https://github.com/ioquatix/process-daemon"
   },
   {
    "text": "1.0.1"
   },
   {
    "text": "source"
   },
   {
    "text": "Copyright, 2015, by Samuel G. D. Williams"
   },
   {
    "text": "MIT",
    "href": "https://github.com/ioquatix/process-daemon#license"
   }
  ],
  [
   {
    "text": "rainbow",
    "href": "https://github.com/sickill/rainbow"
   },
   {
    "text": "2.2.2"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright (c) Marcin Kulik"
   },
   {
    "text": "MIT",
    "href": "https://github.com/sickill/rainbow/blob/master/LICENSE"
   }
  ],
  [
   {
    "text": "rake",
    "href": "https://github.com/ruby/rake"
   },
   {
    "text": "10.5.0"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright (c) Jim Weirich"
   },
   {
    "text": "MIT",
    "href": "https://github.com/ruby/rake/blob/master/MIT-LICENSE"
   }
  ],
  [
   {
    "text": "redis-rb",
    "href": "https://github.com/redis/redis-rb"
   },
   {
    "text": "3.3.5"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright (c) 2009 Ezra Zygmuntowicz"
   },
   {
    "text": "MIT",
    "href": "https://github.com/redis/redis-rb/blob/master/LICENSE  "
   }
  ],
  [
   {
    "text": "rspec",
    "href": "https://github.com/rspec/rspec"
   },
   {
    "text": "3.7.0"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright © 2009 Chad Humphries, David ChelimskyCopyright © 2006 David Chelimsky, The RSpec Development TeamCopyright © 2005 Steven Baker"
   },
   {
    "text": "MIT",
    "href": "https://github.com/rspec/rspec/blob/master/LICENSE.md"
   }
  ],
  [
   {
    "text": "rspec-core",
    "href": "https://github.com/rspec/rspec-core"
   },
   {
    "text": "3.7.1"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright © 2012 Chad Humphries, David Chelimsky, Myron MarstonCopyright © 2009 Chad Humphries, David ChelimskyCopyright © 2006 David Chelimsky, The RSpec Development Team, Copyright © 2005 Steven Baker"
   },
   {
    "text": "MIT",
    "href": "https://github.com/rspec/rspec-core/blob/master/LICENSE.md"
   }
  ],
  [
   {
    "text": "rspec-expectations",
    "href": "https://github.com/rspec/rspec-expectations"
   },
   {
    "text": "3.7.0"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright © 2012 David Chelimsky, Myron MarstonCopyright © 2006 David Chelimsky, The RSpec Development TeamCopyright © 2005 Steven Baker"
   },
   {
    "text": "MIT",
    "href": "https://github.com/rspec/rspec-expectations/blob/master/LICENSE.md"
   }
  ],
  [
   {
    "text": "rspec-mocks",
    "href": "https://github.com/rspec/rspec-mocks"
   },
   {
    "text": "3.7.0"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright © 2012 David Chelimsky, Myron MarstonCopyright © 2006 David Chelimsky, The RSpec Development TeamCopyright © 2005 Steven Baker"
   },
   {
    "text": "MIT",
    "href": "https://github.com/rspec/rspec-mocks/blob/master/LICENSE.md"
   }
  ],
  [
   {
    "text": "rspec-support",
    "href": "https://github.com/rspec/rspec-support"
   },
   {
    "text": "3.7.0"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright © 2013 David Chelimsky, Myron Marston, Jon Rowe, Sam Phippen, Xavier Shay, Bradley Schaefer"
   },
   {
    "text": "MIT",
    "href": "https://github.com/rspec/rspec-support/blob/master/LICENSE.md"
   }
  ],
  [
   {
    "text": "sys-proctable",
    "href": "https://github.com/djberg96/sys-proctable"
   },
   {
    "text": "1.1.5"
   },
   {
    "text": "gem"
   },
   {
    "text": "(C) 2003-2016 Daniel J. Berger"
   },
   {
    "text": "Apache 2.0",
    "href": "https://www.apache.org/licenses/LICENSE-2.0.txt"
   }
  ],
  [
   {
    "text": "timers",
    "href": "https://github.com/celluloid/timers"
   },
   {
    "text": "4.1.2"
   },
   {
    "text": "gem"
   },
   {
    "text": "Copyright (c) 2012-16 The Celluloid Timers Developers"
   },
   {
    "text": "MIT",
    "href": "https://github.com/socketry/timers/blob/master/LICENSE"
   }
  ]
 ],
 "debian": [
  [
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   },
   {
    "text": ""
   }
  ],
  [
   {
    "text": "adduser",
    "href": "https://packages.debian.org/en/buster/adduser"
   },
   {
    "text": "3.118"
   },
   {
    "text": "add and remove users and groups"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/adduser"
   }
  ],
  [
   {
    "text": "adwaita-icon-theme",
    "href": "https://packages.debian.org/en/buster/adwaita-icon-theme"
   },
   {
    "text": "3.30.1-1"
   },
   {
    "text": "default icon theme of GNOME"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/adwaita-icon-theme"
   }
  ],
  [
   {
    "text": "anacron",
    "href": "https://packages.debian.org/en/buster/anacron"
   },
   {
    "text": "2.3-28"
   },
   {
    "text": "cron-like program that doesn't go by time"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/anacron"
   }
  ],
  [
   {
    "text": "apt",
    "href": "https://packages.debian.org/en/buster/apt"
   },
   {
    "text": "1.8.2.3"
   },
   {
    "text": "commandline package manager"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/apt"
   }
  ],
  [
   {
    "text": "apt-transport-https",
    "href": "https://packages.debian.org/en/buster/apt-transport-https"
   },
   {
    "text": "1.8.2.3"
   },
   {
    "text": "transitional package for https support"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/apt-transport-https"
   }
  ],
  [
   {
    "text": "apt-utils",
    "href": "https://packages.debian.org/en/buster/apt-utils"
   },
   {
    "text": "1.8.2.3"
   },
   {
    "text": "package management related utility programs"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/apt-utils"
   }
  ],
  [
   {
    "text": "base-files",
    "href": "https://packages.debian.org/en/buster/base-files"
   },
   {
    "text": "10.3+deb10u13"
   },
   {
    "text": "Debian base system miscellaneous files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/base-files"
   }
  ],
  [
   {
    "text": "base-passwd",
    "href": "https://packages.debian.org/en/buster/base-passwd"
   },
   {
    "text": "3.5.46"
   },
   {
    "text": "Debian base system master password and group files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/base-passwd"
   }
  ],
  [
   {
    "text": "bash",
    "href": "https://packages.debian.org/en/buster/bash"
   },
   {
    "text": "5.0-4"
   },
   {
    "text": "GNU Bourne Again SHell"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/bash"
   }
  ],
  [
   {
    "text": "bash-completion",
    "href": "https://packages.debian.org/en/buster/bash-completion"
   },
   {
    "text": "1:2.8-6"
   },
   {
    "text": "programmable completion for the bash shell"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/bash-completion"
   }
  ],
  [
   {
    "text": "bridge-utils",
    "href": "https://packages.debian.org/en/buster/bridge-utils"
   },
   {
    "text": "1.6-2"
   },
   {
    "text": "Utilities for configuring the Linux Ethernet bridge"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/bridge-utils"
   }
  ],
  [
   {
    "text": "bsdmainutils",
    "href": "https://packages.debian.org/en/buster/bsdmainutils"
   },
   {
    "text": "11.1.2+b1"
   },
   {
    "text": "collection of more utilities from FreeBSD"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/bsdmainutils"
   }
  ],
  [
   {
    "text": "bsdutils",
    "href": "https://packages.debian.org/en/buster/bsdutils"
   },
   {
    "text": "1:2.33.1-0.1"
   },
   {
    "text": "basic utilities from 4.4BSD-Lite"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/bsdutils"
   }
  ],
  [
   {
    "text": "bundler",
    "href": "https://packages.debian.org/en/buster/bundler"
   },
   {
    "text": "1.17.3-3+deb10u1"
   },
   {
    "text": "Manage Ruby application dependencies"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/bundler"
   }
  ],
  [
   {
    "text": "bzip2",
    "href": "https://packages.debian.org/en/buster/bzip2"
   },
   {
    "text": "1.0.6-9.2~deb10u2"
   },
   {
    "text": "high-quality block-sorting file compressor - utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/bzip2"
   }
  ],
  [
   {
    "text": "ca-certificates",
    "href": "https://packages.debian.org/en/buster/ca-certificates"
   },
   {
    "text": "20200601~deb10u2"
   },
   {
    "text": "Common CA certificates"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ca-certificates"
   }
  ],
  [
   {
    "text": "ca-certificates-java",
    "href": "https://packages.debian.org/en/buster/ca-certificates-java"
   },
   {
    "text": "20190405"
   },
   {
    "text": "Common CA certificates (JKS keystore)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ca-certificates-java"
   }
  ],
  [
   {
    "text": "console-setup",
    "href": "https://packages.debian.org/en/buster/console-setup"
   },
   {
    "text": "1.193~deb10u1"
   },
   {
    "text": "console font and keymap setup program"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/console-setup"
   }
  ],
  [
   {
    "text": "console-setup-freebsd",
    "href": "https://packages.debian.org/en/buster/console-setup-freebsd"
   },
   {
    "text": "1.193~deb10u1"
   },
   {
    "text": "FreeBSD specific part of console-setup"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/console-setup-freebsd"
   }
  ],
  [
   {
    "text": "console-setup-linux",
    "href": "https://packages.debian.org/en/buster/console-setup-linux"
   },
   {
    "text": "1.193~deb10u1"
   },
   {
    "text": "Linux specific part of console-setup"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/console-setup-linux"
   }
  ],
  [
   {
    "text": "coreutils",
    "href": "https://packages.debian.org/en/buster/coreutils"
   },
   {
    "text": "8.30-3"
   },
   {
    "text": "GNU core utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/coreutils"
   }
  ],
  [
   {
    "text": "cron",
    "href": "https://packages.debian.org/en/buster/cron"
   },
   {
    "text": "3.0pl1-134+deb10u1"
   },
   {
    "text": "process scheduling daemon"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/cron"
   }
  ],
  [
   {
    "text": "curl",
    "href": "https://packages.debian.org/en/buster/curl"
   },
   {
    "text": "7.64.0-4+deb10u3"
   },
   {
    "text": "command line tool for transferring data with URL syntax"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/curl"
   }
  ],
  [
   {
    "text": "dash",
    "href": "https://packages.debian.org/en/buster/dash"
   },
   {
    "text": "0.5.10.2-5"
   },
   {
    "text": "POSIX-compliant shell"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/dash"
   }
  ],
  [
   {
    "text": "dbus",
    "href": "https://packages.debian.org/en/buster/dbus"
   },
   {
    "text": "1.12.24-0+deb10u1"
   },
   {
    "text": "simple interprocess messaging system (daemon and utilities)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/dbus"
   }
  ],
  [
   {
    "text": "dbus-user-session",
    "href": "https://packages.debian.org/en/buster/dbus-user-session"
   },
   {
    "text": "1.12.24-0+deb10u1"
   },
   {
    "text": "simple interprocess messaging system (systemd --user integration)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/dbus-user-session"
   }
  ],
  [
   {
    "text": "dc",
    "href": "https://packages.debian.org/en/buster/dc"
   },
   {
    "text": "1.07.1-2+b1"
   },
   {
    "text": "GNU dc arbitrary precision reverse-polish calculator"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/dc"
   }
  ],
  [
   {
    "text": "dconf-gsettings-backend",
    "href": "https://packages.debian.org/en/buster/dconf-gsettings-backend"
   },
   {
    "text": "0.30.1-2"
   },
   {
    "text": "simple configuration storage system - GSettings back-end"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/dconf-gsettings-backend"
   }
  ],
  [
   {
    "text": "dconf-service",
    "href": "https://packages.debian.org/en/buster/dconf-service"
   },
   {
    "text": "0.30.1-2"
   },
   {
    "text": "simple configuration storage system - D-Bus service"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/dconf-service"
   }
  ],
  [
   {
    "text": "debconf",
    "href": "https://packages.debian.org/en/buster/debconf"
   },
   {
    "text": "1.5.71+deb10u1"
   },
   {
    "text": "Debian configuration management system"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/debconf"
   }
  ],
  [
   {
    "text": "debconf-i18n",
    "href": "https://packages.debian.org/en/buster/debconf-i18n"
   },
   {
    "text": "1.5.71+deb10u1"
   },
   {
    "text": "full internationalization support for debconf"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/debconf-i18n"
   }
  ],
  [
   {
    "text": "debian-archive-keyring",
    "href": "https://packages.debian.org/en/buster/debian-archive-keyring"
   },
   {
    "text": "2019.1+deb10u1"
   },
   {
    "text": "GnuPG archive keys of the Debian archive"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/debian-archive-keyring"
   }
  ],
  [
   {
    "text": "debianutils",
    "href": "https://packages.debian.org/en/buster/debianutils"
   },
   {
    "text": "4.8.6.1"
   },
   {
    "text": "Miscellaneous utilities specific to Debian"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/debianutils"
   }
  ],
  [
   {
    "text": "diffutils",
    "href": "https://packages.debian.org/en/buster/diffutils"
   },
   {
    "text": "1:3.7-3"
   },
   {
    "text": "File comparison utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/diffutils"
   }
  ],
  [
   {
    "text": "dmidecode",
    "href": "https://packages.debian.org/en/buster/dmidecode"
   },
   {
    "text": "3.2-1"
   },
   {
    "text": "SMBIOS/DMI table decoder"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/dmidecode"
   }
  ],
  [
   {
    "text": "dmsetup",
    "href": "https://packages.debian.org/en/buster/dmsetup"
   },
   {
    "text": "2:1.02.155-3"
   },
   {
    "text": "Linux Kernel Device Mapper userspace library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/dmsetup"
   }
  ],
  [
   {
    "text": "dphys-swapfile",
    "href": "https://packages.debian.org/en/buster/dphys-swapfile"
   },
   {
    "text": "20100506-5"
   },
   {
    "text": "Autogenerate and use a swap file"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/dphys-swapfile"
   }
  ],
  [
   {
    "text": "dpkg",
    "href": "https://packages.debian.org/en/buster/dpkg"
   },
   {
    "text": "1.19.8"
   },
   {
    "text": "Debian package management system"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/dpkg"
   }
  ],
  [
   {
    "text": "easy-rsa",
    "href": "https://packages.debian.org/en/buster/easy-rsa"
   },
   {
    "text": "3.0.6-1"
   },
   {
    "text": "Simple shell based CA utility"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/easy-rsa"
   }
  ],
  [
   {
    "text": "fake-hwclock",
    "href": "https://packages.debian.org/en/buster/fake-hwclock"
   },
   {
    "text": "0.11"
   },
   {
    "text": "Save/restore system clock on machines without working RTC hardware"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/fake-hwclock"
   }
  ],
  [
   {
    "text": "fdisk",
    "href": "https://packages.debian.org/en/buster/fdisk"
   },
   {
    "text": "2.33.1-0.1"
   },
   {
    "text": "collection of partitioning utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/fdisk"
   }
  ],
  [
   {
    "text": "findutils",
    "href": "https://packages.debian.org/en/buster/findutils"
   },
   {
    "text": "4.6.0+git+20190209-2"
   },
   {
    "text": "utilities for finding files--find, xargs"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/findutils"
   }
  ],
  [
   {
    "text": "firmware-atheros",
    "href": "https://packages.debian.org/en/buster/firmware-atheros"
   },
   {
    "text": "20190114-2"
   },
   {
    "text": "Binary firmware for Atheros wireless cards"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/firmware-atheros"
   }
  ],
  [
   {
    "text": "firmware-brcm80211",
    "href": "https://packages.debian.org/en/buster/firmware-brcm80211"
   },
   {
    "text": "20190114-2"
   },
   {
    "text": "Binary firmware for Broadcom/Cypress 802.11 wireless cards"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/firmware-brcm80211"
   }
  ],
  [
   {
    "text": "firmware-libertas",
    "href": "https://packages.debian.org/en/buster/firmware-libertas"
   },
   {
    "text": "20190114-2"
   },
   {
    "text": "Binary firmware for Marvell wireless cards"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/firmware-libertas"
   }
  ],
  [
   {
    "text": "firmware-realtek",
    "href": "https://packages.debian.org/en/buster/firmware-realtek"
   },
   {
    "text": "20190114-2"
   },
   {
    "text": "Binary firmware for Realtek wired/wifi/BT adapters"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/firmware-realtek"
   }
  ],
  [
   {
    "text": "fontconfig",
    "href": "https://packages.debian.org/en/buster/fontconfig"
   },
   {
    "text": "2.13.1-2"
   },
   {
    "text": "generic font configuration library - support binaries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/fontconfig"
   }
  ],
  [
   {
    "text": "fontconfig-config",
    "href": "https://packages.debian.org/en/buster/fontconfig-config"
   },
   {
    "text": "2.13.1-2"
   },
   {
    "text": "generic font configuration library - configuration"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/fontconfig-config"
   }
  ],
  [
   {
    "text": "fonts-dejavu-core",
    "href": "https://packages.debian.org/en/buster/fonts-dejavu-core"
   },
   {
    "text": "2.37-1"
   },
   {
    "text": "Vera font family derivate with additional characters"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/fonts-dejavu-core"
   }
  ],
  [
   {
    "text": "fonts-liberation",
    "href": "https://packages.debian.org/en/buster/fonts-liberation"
   },
   {
    "text": "1:1.07.4-9"
   },
   {
    "text": "Fonts with the same metrics as Times, Arial and Courier"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/fonts-liberation"
   }
  ],
  [
   {
    "text": "gcc-7-base",
    "href": "https://packages.debian.org/en/buster/gcc-7-base"
   },
   {
    "text": "7.4.0-6"
   },
   {
    "text": "GCC, the GNU Compiler Collection (base package)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/gcc-7-base"
   }
  ],
  [
   {
    "text": "gcc-8-base",
    "href": "https://packages.debian.org/en/buster/gcc-8-base"
   },
   {
    "text": "8.3.0-6"
   },
   {
    "text": "GCC, the GNU Compiler Collection (base package)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/gcc-8-base"
   }
  ],
  [
   {
    "text": "gdbm-l10n",
    "href": "https://packages.debian.org/en/buster/gdbm-l10n"
   },
   {
    "text": "1.18.1-4"
   },
   {
    "text": "GNU dbm database routines (translation files)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/gdbm-l10n"
   }
  ],
  [
   {
    "text": "getty-run",
    "href": "https://packages.debian.org/en/buster/getty-run"
   },
   {
    "text": "2.1.2-25"
   },
   {
    "text": "runscripts to supervise getty processes"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/getty-run"
   }
  ],
  [
   {
    "text": "glib-networking",
    "href": "https://packages.debian.org/en/buster/glib-networking"
   },
   {
    "text": "2.58.0-2+deb10u2"
   },
   {
    "text": "network-related giomodules for GLib"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/glib-networking"
   }
  ],
  [
   {
    "text": "glib-networking-common",
    "href": "https://packages.debian.org/en/buster/glib-networking-common"
   },
   {
    "text": "2.58.0-2+deb10u2"
   },
   {
    "text": "network-related giomodules for GLib - data files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/glib-networking-common"
   }
  ],
  [
   {
    "text": "glib-networking-services",
    "href": "https://packages.debian.org/en/buster/glib-networking-services"
   },
   {
    "text": "2.58.0-2+deb10u2"
   },
   {
    "text": "network-related giomodules for GLib - D-Bus services"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/glib-networking-services"
   }
  ],
  [
   {
    "text": "gnome-icon-theme",
    "href": "https://packages.debian.org/en/buster/gnome-icon-theme"
   },
   {
    "text": "3.12.0-3"
   },
   {
    "text": "GNOME Desktop icon theme"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/gnome-icon-theme"
   }
  ],
  [
   {
    "text": "gpgv",
    "href": "https://packages.debian.org/en/buster/gpgv"
   },
   {
    "text": "2.2.12-1+deb10u2"
   },
   {
    "text": "GNU privacy guard - signature verification tool"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/gpgv"
   }
  ],
  [
   {
    "text": "gpgv1",
    "href": "https://packages.debian.org/en/buster/gpgv1"
   },
   {
    "text": "1.4.23-1"
   },
   {
    "text": "GNU privacy guard - signature verification tool (deprecated \"classic\" version)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/gpgv1"
   }
  ],
  [
   {
    "text": "gpgv2",
    "href": "https://packages.debian.org/en/buster/gpgv2"
   },
   {
    "text": "2.2.12-1+deb10u2"
   },
   {
    "text": "GNU privacy guard - signature verification tool (dummy transitional package)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/gpgv2"
   }
  ],
  [
   {
    "text": "grep",
    "href": "https://packages.debian.org/en/buster/grep"
   },
   {
    "text": "3.3-1"
   },
   {
    "text": "GNU grep, egrep and fgrep"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/grep"
   }
  ],
  [
   {
    "text": "groff-base",
    "href": "https://packages.debian.org/en/buster/groff-base"
   },
   {
    "text": "1.22.4-3+deb10u1"
   },
   {
    "text": "GNU troff text-formatting system (base system components)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/groff-base"
   }
  ],
  [
   {
    "text": "gsettings-desktop-schemas",
    "href": "https://packages.debian.org/en/buster/gsettings-desktop-schemas"
   },
   {
    "text": "3.28.1-1"
   },
   {
    "text": "GSettings desktop-wide schemas"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/gsettings-desktop-schemas"
   }
  ],
  [
   {
    "text": "gtk-update-icon-cache",
    "href": "https://packages.debian.org/en/buster/gtk-update-icon-cache"
   },
   {
    "text": "3.24.5-1"
   },
   {
    "text": "icon theme caching utility"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/gtk-update-icon-cache"
   }
  ],
  [
   {
    "text": "gzip",
    "href": "https://packages.debian.org/en/buster/gzip"
   },
   {
    "text": "1.9-3+deb10u1"
   },
   {
    "text": "GNU compression utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/gzip"
   }
  ],
  [
   {
    "text": "hicolor-icon-theme",
    "href": "https://packages.debian.org/en/buster/hicolor-icon-theme"
   },
   {
    "text": "0.17-2"
   },
   {
    "text": "default fallback theme for FreeDesktop.org icon themes"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/hicolor-icon-theme"
   }
  ],
  [
   {
    "text": "hostname",
    "href": "https://packages.debian.org/en/buster/hostname"
   },
   {
    "text": "3.21"
   },
   {
    "text": "utility to set/show the host name or domain name"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/hostname"
   }
  ],
  [
   {
    "text": "htop",
    "href": "https://packages.debian.org/en/buster/htop"
   },
   {
    "text": "2.2.0-1+b1"
   },
   {
    "text": "interactive processes viewer"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/htop"
   }
  ],
  [
   {
    "text": "ifupdown",
    "href": "https://packages.debian.org/en/buster/ifupdown"
   },
   {
    "text": "0.8.35"
   },
   {
    "text": "high level tools to configure network interfaces"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ifupdown"
   }
  ],
  [
   {
    "text": "ifupdown2",
    "href": "https://packages.debian.org/en/buster/ifupdown2"
   },
   {
    "text": "1.2.5-1"
   },
   {
    "text": "Network Interface Management tool similar to ifupdown"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ifupdown2"
   }
  ],
  [
   {
    "text": "inetutils-traceroute",
    "href": "https://packages.debian.org/en/buster/inetutils-traceroute"
   },
   {
    "text": "2:1.9.4-7+deb10u2"
   },
   {
    "text": "trace the IPv4 route to another host"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/inetutils-traceroute"
   }
  ],
  [
   {
    "text": "info",
    "href": "https://packages.debian.org/en/buster/info"
   },
   {
    "text": "6.5.0.dfsg.1-4+b1"
   },
   {
    "text": "Standalone GNU Info documentation browser"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/info"
   }
  ],
  [
   {
    "text": "init",
    "href": "https://packages.debian.org/en/buster/init"
   },
   {
    "text": "1.56+nmu1"
   },
   {
    "text": "metapackage ensuring an init system is installed"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/init"
   }
  ],
  [
   {
    "text": "init-system-helpers",
    "href": "https://packages.debian.org/en/buster/init-system-helpers"
   },
   {
    "text": "1.56+nmu1"
   },
   {
    "text": "helper tools for all init systems"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/init-system-helpers"
   }
  ],
  [
   {
    "text": "initscripts",
    "href": "https://packages.debian.org/en/buster/initscripts"
   },
   {
    "text": "2.93-8"
   },
   {
    "text": "scripts for initializing and shutting down the system"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/initscripts"
   }
  ],
  [
   {
    "text": "insserv",
    "href": "https://packages.debian.org/en/buster/insserv"
   },
   {
    "text": "1.18.0-2"
   },
   {
    "text": "boot sequence organizer using LSB init.d script dependency information"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/insserv"
   }
  ],
  [
   {
    "text": "install-info",
    "href": "https://packages.debian.org/en/buster/install-info"
   },
   {
    "text": "6.5.0.dfsg.1-4+b1"
   },
   {
    "text": "Manage installed documentation in info format"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/install-info"
   }
  ],
  [
   {
    "text": "iproute2",
    "href": "https://packages.debian.org/en/buster/iproute2"
   },
   {
    "text": "4.20.0-2+deb10u1"
   },
   {
    "text": "networking and traffic control tools"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/iproute2"
   }
  ],
  [
   {
    "text": "ipset",
    "href": "https://packages.debian.org/en/buster/ipset"
   },
   {
    "text": "6.38-1.2"
   },
   {
    "text": "administration tool for kernel IP sets"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ipset"
   }
  ],
  [
   {
    "text": "iptables",
    "href": "https://packages.debian.org/en/buster/iptables"
   },
   {
    "text": "1.8.2-4"
   },
   {
    "text": "administration tools for packet filtering and NAT"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/iptables"
   }
  ],
  [
   {
    "text": "iptables-persistent",
    "href": "https://packages.debian.org/en/buster/iptables-persistent"
   },
   {
    "text": "1.0.11+deb10u1"
   },
   {
    "text": "boot-time loader for netfilter rules, iptables plugin"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/iptables-persistent"
   }
  ],
  [
   {
    "text": "iputils-ping",
    "href": "https://packages.debian.org/en/buster/iputils-ping"
   },
   {
    "text": "3:20180629-2+deb10u2"
   },
   {
    "text": "Tools to test the reachability of network hosts"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/iputils-ping"
   }
  ],
  [
   {
    "text": "isc-dhcp-client",
    "href": "https://packages.debian.org/en/buster/isc-dhcp-client"
   },
   {
    "text": "4.4.1-2+deb10u2"
   },
   {
    "text": "DHCP client for automatically obtaining an IP address"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/isc-dhcp-client"
   }
  ],
  [
   {
    "text": "isc-dhcp-common",
    "href": "https://packages.debian.org/en/buster/isc-dhcp-common"
   },
   {
    "text": "4.4.1-2+deb10u2"
   },
   {
    "text": "common manpages relevant to all of the isc-dhcp packages"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/isc-dhcp-common"
   }
  ],
  [
   {
    "text": "isc-dhcp-server",
    "href": "https://packages.debian.org/en/buster/isc-dhcp-server"
   },
   {
    "text": "4.4.1-2+deb10u2"
   },
   {
    "text": "ISC DHCP server for automatic IP address assignment"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/isc-dhcp-server"
   }
  ],
  [
   {
    "text": "iw",
    "href": "https://packages.debian.org/en/buster/iw"
   },
   {
    "text": "5.0.1-1"
   },
   {
    "text": "tool for configuring Linux wireless devices"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/iw"
   }
  ],
  [
   {
    "text": "java-common",
    "href": "https://packages.debian.org/en/buster/java-common"
   },
   {
    "text": "0.71"
   },
   {
    "text": "Base package for Java runtimes"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/java-common"
   }
  ],
  [
   {
    "text": "kbd",
    "href": "https://packages.debian.org/en/buster/kbd"
   },
   {
    "text": "2.0.4-4"
   },
   {
    "text": "Linux console font and keytable utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/kbd"
   }
  ],
  [
   {
    "text": "keyboard-configuration",
    "href": "https://packages.debian.org/en/buster/keyboard-configuration"
   },
   {
    "text": "1.193~deb10u1"
   },
   {
    "text": "system-wide keyboard preferences"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/keyboard-configuration"
   }
  ],
  [
   {
    "text": "less",
    "href": "https://packages.debian.org/en/buster/less"
   },
   {
    "text": "487-0.1+b1"
   },
   {
    "text": "pager program similar to more"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/less"
   }
  ],
  [
   {
    "text": "libacl1",
    "href": "https://packages.debian.org/en/buster/libacl1"
   },
   {
    "text": "2.2.53-4"
   },
   {
    "text": "access control list - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libacl1"
   }
  ],
  [
   {
    "text": "libapparmor1",
    "href": "https://packages.debian.org/en/buster/libapparmor1"
   },
   {
    "text": "2.13.2-10"
   },
   {
    "text": "changehat AppArmor library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libapparmor1"
   }
  ],
  [
   {
    "text": "libapt-inst2.0",
    "href": "https://packages.debian.org/en/buster/libapt-inst2.0"
   },
   {
    "text": "1.8.2.3"
   },
   {
    "text": "deb package format runtime library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libapt-inst2.0"
   }
  ],
  [
   {
    "text": "libapt-pkg5.0",
    "href": "https://packages.debian.org/en/buster/libapt-pkg5.0"
   },
   {
    "text": "1.8.2.3"
   },
   {
    "text": "package management runtime library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libapt-pkg5.0"
   }
  ],
  [
   {
    "text": "libargon2-1",
    "href": "https://packages.debian.org/en/buster/libargon2-1"
   },
   {
    "text": "0~20171227-0.2"
   },
   {
    "text": "memory-hard hashing function - runtime library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libargon2-1"
   }
  ],
  [
   {
    "text": "libasound2",
    "href": "https://packages.debian.org/en/buster/libasound2"
   },
   {
    "text": "1.1.8-1"
   },
   {
    "text": "shared library for ALSA applications"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libasound2"
   }
  ],
  [
   {
    "text": "libasound2-data",
    "href": "https://packages.debian.org/en/buster/libasound2-data"
   },
   {
    "text": "1.1.8-1"
   },
   {
    "text": "Configuration files and profiles for ALSA drivers"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libasound2-data"
   }
  ],
  [
   {
    "text": "libatk-bridge2.0-0",
    "href": "https://packages.debian.org/en/buster/libatk-bridge2.0-0"
   },
   {
    "text": "2.30.0-5"
   },
   {
    "text": "AT-SPI 2 toolkit bridge - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libatk-bridge2.0-0"
   }
  ],
  [
   {
    "text": "libatk1.0-0",
    "href": "https://packages.debian.org/en/buster/libatk1.0-0"
   },
   {
    "text": "2.30.0-2"
   },
   {
    "text": "ATK accessibility toolkit"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libatk1.0-0"
   }
  ],
  [
   {
    "text": "libatk1.0-data",
    "href": "https://packages.debian.org/en/buster/libatk1.0-data"
   },
   {
    "text": "2.30.0-2"
   },
   {
    "text": "Common files for the ATK accessibility toolkit"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libatk1.0-data"
   }
  ],
  [
   {
    "text": "libatomic1",
    "href": "https://packages.debian.org/en/buster/libatomic1"
   },
   {
    "text": "8.3.0-6"
   },
   {
    "text": "support library providing __atomic built-in functions"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libatomic1"
   }
  ],
  [
   {
    "text": "libatspi2.0-0",
    "href": "https://packages.debian.org/en/buster/libatspi2.0-0"
   },
   {
    "text": "2.30.0-7"
   },
   {
    "text": "Assistive Technology Service Provider Interface - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libatspi2.0-0"
   }
  ],
  [
   {
    "text": "libattr1",
    "href": "https://packages.debian.org/en/buster/libattr1"
   },
   {
    "text": "1:2.4.48-4"
   },
   {
    "text": "extended attribute handling - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libattr1"
   }
  ],
  [
   {
    "text": "libaudit-common",
    "href": "https://packages.debian.org/en/buster/libaudit-common"
   },
   {
    "text": "1:2.8.4-3"
   },
   {
    "text": "Dynamic library for security auditing - common files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libaudit-common"
   }
  ],
  [
   {
    "text": "libaudit1",
    "href": "https://packages.debian.org/en/buster/libaudit1"
   },
   {
    "text": "1:2.8.4-3"
   },
   {
    "text": "Dynamic library for security auditing"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libaudit1"
   }
  ],
  [
   {
    "text": "libavahi-client3",
    "href": "https://packages.debian.org/en/buster/libavahi-client3"
   },
   {
    "text": "0.7-4+deb10u1"
   },
   {
    "text": "Avahi client library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libavahi-client3"
   }
  ],
  [
   {
    "text": "libavahi-common-data",
    "href": "https://packages.debian.org/en/buster/libavahi-common-data"
   },
   {
    "text": "0.7-4+deb10u1"
   },
   {
    "text": "Avahi common data files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libavahi-common-data"
   }
  ],
  [
   {
    "text": "libavahi-common3",
    "href": "https://packages.debian.org/en/buster/libavahi-common3"
   },
   {
    "text": "0.7-4+deb10u1"
   },
   {
    "text": "Avahi common library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libavahi-common3"
   }
  ],
  [
   {
    "text": "libblkid1",
    "href": "https://packages.debian.org/en/buster/libblkid1"
   },
   {
    "text": "2.33.1-0.1"
   },
   {
    "text": "block device ID library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libblkid1"
   }
  ],
  [
   {
    "text": "libbsd0",
    "href": "https://packages.debian.org/en/buster/libbsd0"
   },
   {
    "text": "0.9.1-2+deb10u1"
   },
   {
    "text": "utility functions from BSD systems - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libbsd0"
   }
  ],
  [
   {
    "text": "libbz2-1.0",
    "href": "https://packages.debian.org/en/buster/libbz2-1.0"
   },
   {
    "text": "1.0.6-9.2~deb10u2"
   },
   {
    "text": "high-quality block-sorting file compressor library - runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libbz2-1.0"
   }
  ],
  [
   {
    "text": "libc-ares2",
    "href": "https://packages.debian.org/en/buster/libc-ares2"
   },
   {
    "text": "1.14.0-1+deb10u1"
   },
   {
    "text": "asynchronous name resolver"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libc-ares2"
   }
  ],
  [
   {
    "text": "libc-bin",
    "href": "https://packages.debian.org/en/buster/libc-bin"
   },
   {
    "text": "2.28-10+deb10u2"
   },
   {
    "text": "GNU C Library: Binaries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libc-bin"
   }
  ],
  [
   {
    "text": "libc-l10n",
    "href": "https://packages.debian.org/en/buster/libc-l10n"
   },
   {
    "text": "2.28-10+deb10u2"
   },
   {
    "text": "GNU C Library: localization files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libc-l10n"
   }
  ],
  [
   {
    "text": "libc6",
    "href": "https://packages.debian.org/en/buster/libc6"
   },
   {
    "text": "2.28-10+deb10u2"
   },
   {
    "text": "GNU C Library: Shared libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libc6"
   }
  ],
  [
   {
    "text": "libcairo-gobject2",
    "href": "https://packages.debian.org/en/buster/libcairo-gobject2"
   },
   {
    "text": "1.16.0-4+deb10u1"
   },
   {
    "text": "Cairo 2D vector graphics library (GObject library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcairo-gobject2"
   }
  ],
  [
   {
    "text": "libcairo2",
    "href": "https://packages.debian.org/en/buster/libcairo2"
   },
   {
    "text": "1.16.0-4+deb10u1"
   },
   {
    "text": "Cairo 2D vector graphics library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcairo2"
   }
  ],
  [
   {
    "text": "libcap-ng0",
    "href": "https://packages.debian.org/en/buster/libcap-ng0"
   },
   {
    "text": "0.7.9-2"
   },
   {
    "text": "An alternate POSIX capabilities library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcap-ng0"
   }
  ],
  [
   {
    "text": "libcap2",
    "href": "https://packages.debian.org/en/buster/libcap2"
   },
   {
    "text": "1:2.25-2"
   },
   {
    "text": "POSIX 1003.1e capabilities (library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcap2"
   }
  ],
  [
   {
    "text": "libcap2-bin",
    "href": "https://packages.debian.org/en/buster/libcap2-bin"
   },
   {
    "text": "1:2.25-2"
   },
   {
    "text": "POSIX 1003.1e capabilities (utilities)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcap2-bin"
   }
  ],
  [
   {
    "text": "libcolord2",
    "href": "https://packages.debian.org/en/buster/libcolord2"
   },
   {
    "text": "1.4.3-4"
   },
   {
    "text": "system service to manage device colour profiles -- runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcolord2"
   }
  ],
  [
   {
    "text": "libcom-err2",
    "href": "https://packages.debian.org/en/buster/libcom-err2"
   },
   {
    "text": "1.44.5-1+deb10u3"
   },
   {
    "text": "common error description library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcom-err2"
   }
  ],
  [
   {
    "text": "libcroco3",
    "href": "https://packages.debian.org/en/buster/libcroco3"
   },
   {
    "text": "0.6.12-3"
   },
   {
    "text": "Cascading Style Sheet (CSS) parsing and manipulation toolkit"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcroco3"
   }
  ],
  [
   {
    "text": "libcryptsetup12",
    "href": "https://packages.debian.org/en/buster/libcryptsetup12"
   },
   {
    "text": "2:2.1.0-5+deb10u2"
   },
   {
    "text": "disk encryption support - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcryptsetup12"
   }
  ],
  [
   {
    "text": "libcups2",
    "href": "https://packages.debian.org/en/buster/libcups2"
   },
   {
    "text": "2.2.10-6+deb10u6"
   },
   {
    "text": "Common UNIX Printing System(tm) - Core library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcups2"
   }
  ],
  [
   {
    "text": "libcurl4",
    "href": "https://packages.debian.org/en/buster/libcurl4"
   },
   {
    "text": "7.64.0-4+deb10u3"
   },
   {
    "text": "easy-to-use client-side URL transfer library (OpenSSL flavour)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libcurl4"
   }
  ],
  [
   {
    "text": "libdatrie1",
    "href": "https://packages.debian.org/en/buster/libdatrie1"
   },
   {
    "text": "0.2.12-2"
   },
   {
    "text": "Double-array trie library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdatrie1"
   }
  ],
  [
   {
    "text": "libdb5.3",
    "href": "https://packages.debian.org/en/buster/libdb5.3"
   },
   {
    "text": "5.3.28+dfsg1-0.5"
   },
   {
    "text": "Berkeley v5.3 Database Libraries [runtime]"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdb5.3"
   }
  ],
  [
   {
    "text": "libdbi-perl",
    "href": "https://packages.debian.org/en/buster/libdbi-perl"
   },
   {
    "text": "1.642-1+deb10u2"
   },
   {
    "text": "Perl Database Interface (DBI)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdbi-perl"
   }
  ],
  [
   {
    "text": "libdbus-1-3",
    "href": "https://packages.debian.org/en/buster/libdbus-1-3"
   },
   {
    "text": "1.12.24-0+deb10u1"
   },
   {
    "text": "simple interprocess messaging system (library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdbus-1-3"
   }
  ],
  [
   {
    "text": "libdconf1",
    "href": "https://packages.debian.org/en/buster/libdconf1"
   },
   {
    "text": "0.30.1-2"
   },
   {
    "text": "simple configuration storage system - runtime library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdconf1"
   }
  ],
  [
   {
    "text": "libdebconfclient0",
    "href": "https://packages.debian.org/en/buster/libdebconfclient0"
   },
   {
    "text": "0.249"
   },
   {
    "text": "Debian Configuration Management System (C-implementation library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdebconfclient0"
   }
  ],
  [
   {
    "text": "libdevmapper1.02.1",
    "href": "https://packages.debian.org/en/buster/libdevmapper1.02.1"
   },
   {
    "text": "2:1.02.155-3"
   },
   {
    "text": "Linux Kernel Device Mapper userspace library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdevmapper1.02.1"
   }
  ],
  [
   {
    "text": "libdns-export1104",
    "href": "https://packages.debian.org/en/buster/libdns-export1104"
   },
   {
    "text": "1:9.11.5.P4+dfsg-5.1+deb10u8"
   },
   {
    "text": "Exported DNS Shared Library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdns-export1104"
   }
  ],
  [
   {
    "text": "libdrm-amdgpu1",
    "href": "https://packages.debian.org/en/buster/libdrm-amdgpu1"
   },
   {
    "text": "2.4.97-1"
   },
   {
    "text": "Userspace interface to amdgpu-specific kernel DRM services -- runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdrm-amdgpu1"
   }
  ],
  [
   {
    "text": "libdrm-common",
    "href": "https://packages.debian.org/en/buster/libdrm-common"
   },
   {
    "text": "2.4.97-1"
   },
   {
    "text": "Userspace interface to kernel DRM services -- common files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdrm-common"
   }
  ],
  [
   {
    "text": "libdrm-etnaviv1",
    "href": "https://packages.debian.org/en/buster/libdrm-etnaviv1"
   },
   {
    "text": "2.4.97-1"
   },
   {
    "text": "Userspace interface to etnaviv-specific kernel DRM services -- runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdrm-etnaviv1"
   }
  ],
  [
   {
    "text": "libdrm-nouveau2",
    "href": "https://packages.debian.org/en/buster/libdrm-nouveau2"
   },
   {
    "text": "2.4.97-1"
   },
   {
    "text": "Userspace interface to nouveau-specific kernel DRM services -- runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdrm-nouveau2"
   }
  ],
  [
   {
    "text": "libdrm-radeon1",
    "href": "https://packages.debian.org/en/buster/libdrm-radeon1"
   },
   {
    "text": "2.4.97-1"
   },
   {
    "text": "Userspace interface to radeon-specific kernel DRM services -- runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdrm-radeon1"
   }
  ],
  [
   {
    "text": "libdrm2",
    "href": "https://packages.debian.org/en/buster/libdrm2"
   },
   {
    "text": "2.4.97-1"
   },
   {
    "text": "Userspace interface to kernel DRM services -- runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libdrm2"
   }
  ],
  [
   {
    "text": "libedit2",
    "href": "https://packages.debian.org/en/buster/libedit2"
   },
   {
    "text": "3.1-20181209-1"
   },
   {
    "text": "BSD editline and history libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libedit2"
   }
  ],
  [
   {
    "text": "libeinfo1",
    "href": "https://packages.debian.org/en/buster/libeinfo1"
   },
   {
    "text": "0.40.3-1"
   },
   {
    "text": "dependency based service manager (pretty console display library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libeinfo1"
   }
  ],
  [
   {
    "text": "libelf1",
    "href": "https://packages.debian.org/en/buster/libelf1"
   },
   {
    "text": "0.176-1.1"
   },
   {
    "text": "library to read and write ELF files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libelf1"
   }
  ],
  [
   {
    "text": "libepoxy0",
    "href": "https://packages.debian.org/en/buster/libepoxy0"
   },
   {
    "text": "1.5.3-0.1"
   },
   {
    "text": "OpenGL function pointer management library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libepoxy0"
   }
  ],
  [
   {
    "text": "libestr0",
    "href": "https://packages.debian.org/en/buster/libestr0"
   },
   {
    "text": "0.1.10-2.1"
   },
   {
    "text": "Helper functions for handling strings (lib)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libestr0"
   }
  ],
  [
   {
    "text": "libevent-2.1-6",
    "href": "https://packages.debian.org/en/buster/libevent-2.1-6"
   },
   {
    "text": "2.1.8-stable-4"
   },
   {
    "text": "Asynchronous event notification library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libevent-2.1-6"
   }
  ],
  [
   {
    "text": "libevent-core-2.1-6",
    "href": "https://packages.debian.org/en/buster/libevent-core-2.1-6"
   },
   {
    "text": "2.1.8-stable-4"
   },
   {
    "text": "Asynchronous event notification library (core)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libevent-core-2.1-6"
   }
  ],
  [
   {
    "text": "libexpat1",
    "href": "https://packages.debian.org/en/buster/libexpat1"
   },
   {
    "text": "2.2.6-2+deb10u6"
   },
   {
    "text": "XML parsing C library - runtime library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libexpat1"
   }
  ],
  [
   {
    "text": "libfastjson4",
    "href": "https://packages.debian.org/en/buster/libfastjson4"
   },
   {
    "text": "0.99.8-2"
   },
   {
    "text": "fast json library for C"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libfastjson4"
   }
  ],
  [
   {
    "text": "libfdisk1",
    "href": "https://packages.debian.org/en/buster/libfdisk1"
   },
   {
    "text": "2.33.1-0.1"
   },
   {
    "text": "fdisk partitioning library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libfdisk1"
   }
  ],
  [
   {
    "text": "libffi6",
    "href": "https://packages.debian.org/en/buster/libffi6"
   },
   {
    "text": "3.2.1-9"
   },
   {
    "text": "Foreign Function Interface library runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libffi6"
   }
  ],
  [
   {
    "text": "libfontconfig1",
    "href": "https://packages.debian.org/en/buster/libfontconfig1"
   },
   {
    "text": "2.13.1-2"
   },
   {
    "text": "generic font configuration library - runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libfontconfig1"
   }
  ],
  [
   {
    "text": "libfreetype6",
    "href": "https://packages.debian.org/en/buster/libfreetype6"
   },
   {
    "text": "2.9.1-3+deb10u3"
   },
   {
    "text": "FreeType 2 font engine, shared library files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libfreetype6"
   }
  ],
  [
   {
    "text": "libfribidi0",
    "href": "https://packages.debian.org/en/buster/libfribidi0"
   },
   {
    "text": "1.0.5-3.1+deb10u2"
   },
   {
    "text": "Free Implementation of the Unicode BiDi algorithm"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libfribidi0"
   }
  ],
  [
   {
    "text": "libgail-common",
    "href": "https://packages.debian.org/en/buster/libgail-common"
   },
   {
    "text": "2.24.32-3"
   },
   {
    "text": "GNOME Accessibility Implementation Library -- common modules"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgail-common"
   }
  ],
  [
   {
    "text": "libgail18",
    "href": "https://packages.debian.org/en/buster/libgail18"
   },
   {
    "text": "2.24.32-3"
   },
   {
    "text": "GNOME Accessibility Implementation Library -- shared libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgail18"
   }
  ],
  [
   {
    "text": "libgcc1",
    "href": "https://packages.debian.org/en/buster/libgcc1"
   },
   {
    "text": "1:8.3.0-6"
   },
   {
    "text": "GCC support library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgcc1"
   }
  ],
  [
   {
    "text": "libgcrypt20",
    "href": "https://packages.debian.org/en/buster/libgcrypt20"
   },
   {
    "text": "1.8.4-5+deb10u1"
   },
   {
    "text": "LGPL Crypto library - runtime library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgcrypt20"
   }
  ],
  [
   {
    "text": "libgdbm-compat4",
    "href": "https://packages.debian.org/en/buster/libgdbm-compat4"
   },
   {
    "text": "1.18.1-4"
   },
   {
    "text": "GNU dbm database routines (legacy support runtime version)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgdbm-compat4"
   }
  ],
  [
   {
    "text": "libgdbm6",
    "href": "https://packages.debian.org/en/buster/libgdbm6"
   },
   {
    "text": "1.18.1-4"
   },
   {
    "text": "GNU dbm database routines (runtime version)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgdbm6"
   }
  ],
  [
   {
    "text": "libgdk-pixbuf2.0-0",
    "href": "https://packages.debian.org/en/buster/libgdk-pixbuf2.0-0"
   },
   {
    "text": "2.38.1+dfsg-1"
   },
   {
    "text": "GDK Pixbuf library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgdk-pixbuf2.0-0"
   }
  ],
  [
   {
    "text": "libgdk-pixbuf2.0-bin",
    "href": "https://packages.debian.org/en/buster/libgdk-pixbuf2.0-bin"
   },
   {
    "text": "2.38.1+dfsg-1"
   },
   {
    "text": "GDK Pixbuf library (thumbnailer)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgdk-pixbuf2.0-bin"
   }
  ],
  [
   {
    "text": "libgdk-pixbuf2.0-common",
    "href": "https://packages.debian.org/en/buster/libgdk-pixbuf2.0-common"
   },
   {
    "text": "2.38.1+dfsg-1"
   },
   {
    "text": "GDK Pixbuf library - data files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgdk-pixbuf2.0-common"
   }
  ],
  [
   {
    "text": "libgif7",
    "href": "https://packages.debian.org/en/buster/libgif7"
   },
   {
    "text": "5.1.4-3+deb10u1"
   },
   {
    "text": "library for GIF images (library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgif7"
   }
  ],
  [
   {
    "text": "libgl1",
    "href": "https://packages.debian.org/en/buster/libgl1"
   },
   {
    "text": "1.1.0-1"
   },
   {
    "text": "Vendor neutral GL dispatch library -- legacy GL support"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgl1"
   }
  ],
  [
   {
    "text": "libgl1-mesa-dri",
    "href": "https://packages.debian.org/en/buster/libgl1-mesa-dri"
   },
   {
    "text": "18.3.6-2+deb10u1"
   },
   {
    "text": "free implementation of the OpenGL API -- DRI modules"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgl1-mesa-dri"
   }
  ],
  [
   {
    "text": "libglapi-mesa",
    "href": "https://packages.debian.org/en/buster/libglapi-mesa"
   },
   {
    "text": "18.3.6-2+deb10u1"
   },
   {
    "text": "free implementation of the GL API -- shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libglapi-mesa"
   }
  ],
  [
   {
    "text": "libglib2.0-0",
    "href": "https://packages.debian.org/en/buster/libglib2.0-0"
   },
   {
    "text": "2.58.3-2+deb10u4"
   },
   {
    "text": "GLib library of C routines"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libglib2.0-0"
   }
  ],
  [
   {
    "text": "libglib2.0-data",
    "href": "https://packages.debian.org/en/buster/libglib2.0-data"
   },
   {
    "text": "2.58.3-2+deb10u4"
   },
   {
    "text": "Common files for GLib library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libglib2.0-data"
   }
  ],
  [
   {
    "text": "libglvnd0",
    "href": "https://packages.debian.org/en/buster/libglvnd0"
   },
   {
    "text": "1.1.0-1"
   },
   {
    "text": "Vendor neutral GL dispatch library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libglvnd0"
   }
  ],
  [
   {
    "text": "libglx-mesa0",
    "href": "https://packages.debian.org/en/buster/libglx-mesa0"
   },
   {
    "text": "18.3.6-2+deb10u1"
   },
   {
    "text": "free implementation of the OpenGL API -- GLX vendor library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libglx-mesa0"
   }
  ],
  [
   {
    "text": "libglx0",
    "href": "https://packages.debian.org/en/buster/libglx0"
   },
   {
    "text": "1.1.0-1"
   },
   {
    "text": "Vendor neutral GL dispatch library -- GLX support"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libglx0"
   }
  ],
  [
   {
    "text": "libgmp10",
    "href": "https://packages.debian.org/en/buster/libgmp10"
   },
   {
    "text": "2:6.1.2+dfsg-4+deb10u1"
   },
   {
    "text": "Multiprecision arithmetic library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgmp10"
   }
  ],
  [
   {
    "text": "libgnutls30",
    "href": "https://packages.debian.org/en/buster/libgnutls30"
   },
   {
    "text": "3.6.7-4+deb10u9"
   },
   {
    "text": "GNU TLS library - main runtime library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgnutls30"
   }
  ],
  [
   {
    "text": "libgpg-error0",
    "href": "https://packages.debian.org/en/buster/libgpg-error0"
   },
   {
    "text": "1.35-1"
   },
   {
    "text": "GnuPG development runtime library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgpg-error0"
   }
  ],
  [
   {
    "text": "libgpm2",
    "href": "https://packages.debian.org/en/buster/libgpm2"
   },
   {
    "text": "1.20.7-5"
   },
   {
    "text": "General Purpose Mouse - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgpm2"
   }
  ],
  [
   {
    "text": "libgraphite2-3",
    "href": "https://packages.debian.org/en/buster/libgraphite2-3"
   },
   {
    "text": "1.3.13-7"
   },
   {
    "text": "Font rendering engine for Complex Scripts -- library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgraphite2-3"
   }
  ],
  [
   {
    "text": "libgssapi-krb5-2",
    "href": "https://packages.debian.org/en/buster/libgssapi-krb5-2"
   },
   {
    "text": "1.17-3+deb10u5"
   },
   {
    "text": "MIT Kerberos runtime libraries - krb5 GSS-API Mechanism"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgssapi-krb5-2"
   }
  ],
  [
   {
    "text": "libgtk-3-0",
    "href": "https://packages.debian.org/en/buster/libgtk-3-0"
   },
   {
    "text": "3.24.5-1"
   },
   {
    "text": "GTK+ graphical user interface library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgtk-3-0"
   }
  ],
  [
   {
    "text": "libgtk-3-bin",
    "href": "https://packages.debian.org/en/buster/libgtk-3-bin"
   },
   {
    "text": "3.24.5-1"
   },
   {
    "text": "programs for the GTK+ graphical user interface library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgtk-3-bin"
   }
  ],
  [
   {
    "text": "libgtk-3-common",
    "href": "https://packages.debian.org/en/buster/libgtk-3-common"
   },
   {
    "text": "3.24.5-1"
   },
   {
    "text": "common files for the GTK+ graphical user interface library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgtk-3-common"
   }
  ],
  [
   {
    "text": "libgtk2.0-0",
    "href": "https://packages.debian.org/en/buster/libgtk2.0-0"
   },
   {
    "text": "2.24.32-3"
   },
   {
    "text": "GTK+ graphical user interface library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgtk2.0-0"
   }
  ],
  [
   {
    "text": "libgtk2.0-bin",
    "href": "https://packages.debian.org/en/buster/libgtk2.0-bin"
   },
   {
    "text": "2.24.32-3"
   },
   {
    "text": "programs for the GTK+ graphical user interface library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgtk2.0-bin"
   }
  ],
  [
   {
    "text": "libgtk2.0-common",
    "href": "https://packages.debian.org/en/buster/libgtk2.0-common"
   },
   {
    "text": "2.24.32-3"
   },
   {
    "text": "common files for the GTK+ graphical user interface library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libgtk2.0-common"
   }
  ],
  [
   {
    "text": "libharfbuzz0b",
    "href": "https://packages.debian.org/en/buster/libharfbuzz0b"
   },
   {
    "text": "2.3.1-1"
   },
   {
    "text": "OpenType text shaping engine (shared library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libharfbuzz0b"
   }
  ],
  [
   {
    "text": "libhiredis0.14",
    "href": "https://packages.debian.org/en/buster/libhiredis0.14"
   },
   {
    "text": "0.14.0-3"
   },
   {
    "text": "minimalistic C client library for Redis"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libhiredis0.14"
   }
  ],
  [
   {
    "text": "libhogweed4",
    "href": "https://packages.debian.org/en/buster/libhogweed4"
   },
   {
    "text": "3.4.1-1+deb10u1"
   },
   {
    "text": "low level cryptographic library (public-key cryptos)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libhogweed4"
   }
  ],
  [
   {
    "text": "libicu63",
    "href": "https://packages.debian.org/en/buster/libicu63"
   },
   {
    "text": "63.1-6+deb10u3"
   },
   {
    "text": "International Components for Unicode"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libicu63"
   }
  ],
  [
   {
    "text": "libident",
    "href": "https://packages.debian.org/en/buster/libident"
   },
   {
    "text": "0.22-3.1"
   },
   {
    "text": "simple RFC1413 client library - runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libident"
   }
  ],
  [
   {
    "text": "libidn11",
    "href": "https://packages.debian.org/en/buster/libidn11"
   },
   {
    "text": "1.33-2.2"
   },
   {
    "text": "GNU Libidn library, implementation of IETF IDN specifications"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libidn11"
   }
  ],
  [
   {
    "text": "libidn2-0",
    "href": "https://packages.debian.org/en/buster/libidn2-0"
   },
   {
    "text": "2.0.5-1+deb10u1"
   },
   {
    "text": "Internationalized domain names (IDNA2008/TR46) library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libidn2-0"
   }
  ],
  [
   {
    "text": "libip4tc0",
    "href": "https://packages.debian.org/en/buster/libip4tc0"
   },
   {
    "text": "1.8.2-4"
   },
   {
    "text": "netfilter libip4tc library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libip4tc0"
   }
  ],
  [
   {
    "text": "libip6tc0",
    "href": "https://packages.debian.org/en/buster/libip6tc0"
   },
   {
    "text": "1.8.2-4"
   },
   {
    "text": "netfilter libip6tc library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libip6tc0"
   }
  ],
  [
   {
    "text": "libipset11",
    "href": "https://packages.debian.org/en/buster/libipset11"
   },
   {
    "text": "6.38-1.2"
   },
   {
    "text": "library for IP sets"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libipset11"
   }
  ],
  [
   {
    "text": "libiptc0",
    "href": "https://packages.debian.org/en/buster/libiptc0"
   },
   {
    "text": "1.8.2-4"
   },
   {
    "text": "netfilter libiptc library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libiptc0"
   }
  ],
  [
   {
    "text": "libirs-export161",
    "href": "https://packages.debian.org/en/buster/libirs-export161"
   },
   {
    "text": "1:9.11.5.P4+dfsg-5.1+deb10u8"
   },
   {
    "text": "Exported IRS Shared Library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libirs-export161"
   }
  ],
  [
   {
    "text": "libisc-export1100",
    "href": "https://packages.debian.org/en/buster/libisc-export1100"
   },
   {
    "text": "1:9.11.5.P4+dfsg-5.1+deb10u8"
   },
   {
    "text": "Exported ISC Shared Library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libisc-export1100"
   }
  ],
  [
   {
    "text": "libisccfg-export163",
    "href": "https://packages.debian.org/en/buster/libisccfg-export163"
   },
   {
    "text": "1:9.11.5.P4+dfsg-5.1+deb10u8"
   },
   {
    "text": "Exported ISC CFG Shared Library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libisccfg-export163"
   }
  ],
  [
   {
    "text": "libiw30",
    "href": "https://packages.debian.org/en/buster/libiw30"
   },
   {
    "text": "30~pre9-13"
   },
   {
    "text": "Wireless tools - library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libiw30"
   }
  ],
  [
   {
    "text": "libjbig0",
    "href": "https://packages.debian.org/en/buster/libjbig0"
   },
   {
    "text": "2.1-3.1+b2"
   },
   {
    "text": "JBIGkit libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libjbig0"
   }
  ],
  [
   {
    "text": "libjpeg62-turbo",
    "href": "https://packages.debian.org/en/buster/libjpeg62-turbo"
   },
   {
    "text": "1:1.5.2-2+deb10u1"
   },
   {
    "text": "libjpeg-turbo JPEG runtime library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libjpeg62-turbo"
   }
  ],
  [
   {
    "text": "libjs-jquery",
    "href": "https://packages.debian.org/en/buster/libjs-jquery"
   },
   {
    "text": "3.3.1~dfsg-3+deb10u1"
   },
   {
    "text": "JavaScript library for dynamic web applications"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libjs-jquery"
   }
  ],
  [
   {
    "text": "libjson-c3",
    "href": "https://packages.debian.org/en/buster/libjson-c3"
   },
   {
    "text": "0.12.1+ds-2+deb10u1"
   },
   {
    "text": "JSON manipulation library - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libjson-c3"
   }
  ],
  [
   {
    "text": "libjson-glib-1.0-0",
    "href": "https://packages.debian.org/en/buster/libjson-glib-1.0-0"
   },
   {
    "text": "1.4.4-2"
   },
   {
    "text": "GLib JSON manipulation library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libjson-glib-1.0-0"
   }
  ],
  [
   {
    "text": "libjson-glib-1.0-common",
    "href": "https://packages.debian.org/en/buster/libjson-glib-1.0-common"
   },
   {
    "text": "1.4.4-2"
   },
   {
    "text": "GLib JSON manipulation library (common files)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libjson-glib-1.0-common"
   }
  ],
  [
   {
    "text": "libk5crypto3",
    "href": "https://packages.debian.org/en/buster/libk5crypto3"
   },
   {
    "text": "1.17-3+deb10u5"
   },
   {
    "text": "MIT Kerberos runtime libraries - Crypto Library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libk5crypto3"
   }
  ],
  [
   {
    "text": "libkeyutils1",
    "href": "https://packages.debian.org/en/buster/libkeyutils1"
   },
   {
    "text": "1.6-6"
   },
   {
    "text": "Linux Key Management Utilities (library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libkeyutils1"
   }
  ],
  [
   {
    "text": "libkmod2",
    "href": "https://packages.debian.org/en/buster/libkmod2"
   },
   {
    "text": "26-1"
   },
   {
    "text": "libkmod shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libkmod2"
   }
  ],
  [
   {
    "text": "libkrb5-3",
    "href": "https://packages.debian.org/en/buster/libkrb5-3"
   },
   {
    "text": "1.17-3+deb10u5"
   },
   {
    "text": "MIT Kerberos runtime libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libkrb5-3"
   }
  ],
  [
   {
    "text": "libkrb5support0",
    "href": "https://packages.debian.org/en/buster/libkrb5support0"
   },
   {
    "text": "1.17-3+deb10u5"
   },
   {
    "text": "MIT Kerberos runtime libraries - Support library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libkrb5support0"
   }
  ],
  [
   {
    "text": "liblcms2-2",
    "href": "https://packages.debian.org/en/buster/liblcms2-2"
   },
   {
    "text": "2.9-3"
   },
   {
    "text": "Little CMS 2 color management library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/liblcms2-2"
   }
  ],
  [
   {
    "text": "libldap-2.4-2",
    "href": "https://packages.debian.org/en/buster/libldap-2.4-2"
   },
   {
    "text": "2.4.47+dfsg-3+deb10u7"
   },
   {
    "text": "OpenLDAP libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libldap-2.4-2"
   }
  ],
  [
   {
    "text": "libldap-common",
    "href": "https://packages.debian.org/en/buster/libldap-common"
   },
   {
    "text": "2.4.47+dfsg-3+deb10u7"
   },
   {
    "text": "OpenLDAP common files for libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libldap-common"
   }
  ],
  [
   {
    "text": "libllvm7",
    "href": "https://packages.debian.org/en/buster/libllvm7"
   },
   {
    "text": "1:7.0.1-8+deb10u2"
   },
   {
    "text": "Modular compiler and toolchain technologies, runtime library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libllvm7"
   }
  ],
  [
   {
    "text": "liblocale-gettext-perl",
    "href": "https://packages.debian.org/en/buster/liblocale-gettext-perl"
   },
   {
    "text": "1.07-3+b4"
   },
   {
    "text": "module using libc functions for internationalization in Perl"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/liblocale-gettext-perl"
   }
  ],
  [
   {
    "text": "liblognorm5",
    "href": "https://packages.debian.org/en/buster/liblognorm5"
   },
   {
    "text": "2.0.5-1"
   },
   {
    "text": "log normalizing library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/liblognorm5"
   }
  ],
  [
   {
    "text": "libltdl7",
    "href": "https://packages.debian.org/en/buster/libltdl7"
   },
   {
    "text": "2.4.6-9"
   },
   {
    "text": "System independent dlopen wrapper for GNU libtool"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libltdl7"
   }
  ],
  [
   {
    "text": "liblua5.1-0",
    "href": "https://packages.debian.org/en/buster/liblua5.1-0"
   },
   {
    "text": "5.1.5-8.1+b2"
   },
   {
    "text": "Shared library for the Lua interpreter version 5.1"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/liblua5.1-0"
   }
  ],
  [
   {
    "text": "liblua5.2-0",
    "href": "https://packages.debian.org/en/buster/liblua5.2-0"
   },
   {
    "text": "5.2.4-1.1+b2"
   },
   {
    "text": "Shared library for the Lua interpreter version 5.2"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/liblua5.2-0"
   }
  ],
  [
   {
    "text": "liblz4-1",
    "href": "https://packages.debian.org/en/buster/liblz4-1"
   },
   {
    "text": "1.8.3-1+deb10u1"
   },
   {
    "text": "Fast LZ compression algorithm library - runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/liblz4-1"
   }
  ],
  [
   {
    "text": "liblzma5",
    "href": "https://packages.debian.org/en/buster/liblzma5"
   },
   {
    "text": "5.2.4-1+deb10u1"
   },
   {
    "text": "XZ-format compression library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/liblzma5"
   }
  ],
  [
   {
    "text": "liblzo2-2",
    "href": "https://packages.debian.org/en/buster/liblzo2-2"
   },
   {
    "text": "2.10-0.1"
   },
   {
    "text": "data compression library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/liblzo2-2"
   }
  ],
  [
   {
    "text": "libmaxminddb0",
    "href": "https://packages.debian.org/en/buster/libmaxminddb0"
   },
   {
    "text": "1.3.2-1+deb10u1"
   },
   {
    "text": "IP geolocation database library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libmaxminddb0"
   }
  ],
  [
   {
    "text": "libmnl-dev",
    "href": "https://packages.debian.org/en/buster/libmnl-dev"
   },
   {
    "text": "1.0.4-2"
   },
   {
    "text": "minimalistic Netlink communication library (devel)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libmnl-dev"
   }
  ],
  [
   {
    "text": "libmnl0",
    "href": "https://packages.debian.org/en/buster/libmnl0"
   },
   {
    "text": "1.0.4-2"
   },
   {
    "text": "minimalistic Netlink communication library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libmnl0"
   }
  ],
  [
   {
    "text": "libmount1",
    "href": "https://packages.debian.org/en/buster/libmount1"
   },
   {
    "text": "2.33.1-0.1"
   },
   {
    "text": "device mounting library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libmount1"
   }
  ],
  [
   {
    "text": "libmtp-common",
    "href": "https://packages.debian.org/en/buster/libmtp-common"
   },
   {
    "text": "1.1.16-2"
   },
   {
    "text": "Media Transfer Protocol (MTP) common files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libmtp-common"
   }
  ],
  [
   {
    "text": "libmtp-runtime",
    "href": "https://packages.debian.org/en/buster/libmtp-runtime"
   },
   {
    "text": "1.1.16-2"
   },
   {
    "text": "Media Transfer Protocol (MTP) runtime tools"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libmtp-runtime"
   }
  ],
  [
   {
    "text": "libmtp9",
    "href": "https://packages.debian.org/en/buster/libmtp9"
   },
   {
    "text": "1.1.16-2"
   },
   {
    "text": "Media Transfer Protocol (MTP) library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libmtp9"
   }
  ],
  [
   {
    "text": "libncurses6",
    "href": "https://packages.debian.org/en/buster/libncurses6"
   },
   {
    "text": "6.1+20181013-2+deb10u3"
   },
   {
    "text": "shared libraries for terminal handling"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libncurses6"
   }
  ],
  [
   {
    "text": "libncursesw6",
    "href": "https://packages.debian.org/en/buster/libncursesw6"
   },
   {
    "text": "6.1+20181013-2+deb10u3"
   },
   {
    "text": "shared libraries for terminal handling (wide character support)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libncursesw6"
   }
  ],
  [
   {
    "text": "libnet1",
    "href": "https://packages.debian.org/en/buster/libnet1"
   },
   {
    "text": "1.1.6+dfsg-3.1"
   },
   {
    "text": "library for the construction and handling of network packets"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnet1"
   }
  ],
  [
   {
    "text": "libnetfilter-conntrack3",
    "href": "https://packages.debian.org/en/buster/libnetfilter-conntrack3"
   },
   {
    "text": "1.0.7-1"
   },
   {
    "text": "Netfilter netlink-conntrack library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnetfilter-conntrack3"
   }
  ],
  [
   {
    "text": "libnettle6",
    "href": "https://packages.debian.org/en/buster/libnettle6"
   },
   {
    "text": "3.4.1-1+deb10u1"
   },
   {
    "text": "low level cryptographic library (symmetric and one-way cryptos)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnettle6"
   }
  ],
  [
   {
    "text": "libnfnetlink0",
    "href": "https://packages.debian.org/en/buster/libnfnetlink0"
   },
   {
    "text": "1.0.1-3+b1"
   },
   {
    "text": "Netfilter netlink library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnfnetlink0"
   }
  ],
  [
   {
    "text": "libnftnl11",
    "href": "https://packages.debian.org/en/buster/libnftnl11"
   },
   {
    "text": "1.1.2-2"
   },
   {
    "text": "Netfilter nftables userspace API library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnftnl11"
   }
  ],
  [
   {
    "text": "libnghttp2-14",
    "href": "https://packages.debian.org/en/buster/libnghttp2-14"
   },
   {
    "text": "1.36.0-2+deb10u1"
   },
   {
    "text": "library implementing HTTP/2 protocol (shared library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnghttp2-14"
   }
  ],
  [
   {
    "text": "libnl-3-200",
    "href": "https://packages.debian.org/en/buster/libnl-3-200"
   },
   {
    "text": "3.4.0-1"
   },
   {
    "text": "library for dealing with netlink sockets"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnl-3-200"
   }
  ],
  [
   {
    "text": "libnl-genl-3-200",
    "href": "https://packages.debian.org/en/buster/libnl-genl-3-200"
   },
   {
    "text": "3.4.0-1"
   },
   {
    "text": "library for dealing with netlink sockets - generic netlink"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnl-genl-3-200"
   }
  ],
  [
   {
    "text": "libnl-route-3-200",
    "href": "https://packages.debian.org/en/buster/libnl-route-3-200"
   },
   {
    "text": "3.4.0-1"
   },
   {
    "text": "library for dealing with netlink sockets - route interface"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnl-route-3-200"
   }
  ],
  [
   {
    "text": "libnspr4",
    "href": "https://packages.debian.org/en/buster/libnspr4"
   },
   {
    "text": "2:4.20-1"
   },
   {
    "text": "NetScape Portable Runtime Library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnspr4"
   }
  ],
  [
   {
    "text": "libnss3",
    "href": "https://packages.debian.org/en/buster/libnss3"
   },
   {
    "text": "2:3.42.1-1+deb10u5"
   },
   {
    "text": "Network Security Service libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libnss3"
   }
  ],
  [
   {
    "text": "libp11-kit0",
    "href": "https://packages.debian.org/en/buster/libp11-kit0"
   },
   {
    "text": "0.23.15-2+deb10u1"
   },
   {
    "text": "library for loading and coordinating access to PKCS#11 modules - runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libp11-kit0"
   }
  ],
  [
   {
    "text": "libpam-modules",
    "href": "https://packages.debian.org/en/buster/libpam-modules"
   },
   {
    "text": "1.3.1-5"
   },
   {
    "text": "Pluggable Authentication Modules for PAM"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpam-modules"
   }
  ],
  [
   {
    "text": "libpam-modules-bin",
    "href": "https://packages.debian.org/en/buster/libpam-modules-bin"
   },
   {
    "text": "1.3.1-5"
   },
   {
    "text": "Pluggable Authentication Modules for PAM - helper binaries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpam-modules-bin"
   }
  ],
  [
   {
    "text": "libpam-runtime",
    "href": "https://packages.debian.org/en/buster/libpam-runtime"
   },
   {
    "text": "1.3.1-5"
   },
   {
    "text": "Runtime support for the PAM library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpam-runtime"
   }
  ],
  [
   {
    "text": "libpam-systemd",
    "href": "https://packages.debian.org/en/buster/libpam-systemd"
   },
   {
    "text": "241-7~deb10u8"
   },
   {
    "text": "system and service manager - PAM module"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpam-systemd"
   }
  ],
  [
   {
    "text": "libpam0g",
    "href": "https://packages.debian.org/en/buster/libpam0g"
   },
   {
    "text": "1.3.1-5"
   },
   {
    "text": "Pluggable Authentication Modules library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpam0g"
   }
  ],
  [
   {
    "text": "libpango-1.0-0",
    "href": "https://packages.debian.org/en/buster/libpango-1.0-0"
   },
   {
    "text": "1.42.4-8~deb10u1"
   },
   {
    "text": "Layout and rendering of internationalized text"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpango-1.0-0"
   }
  ],
  [
   {
    "text": "libpangocairo-1.0-0",
    "href": "https://packages.debian.org/en/buster/libpangocairo-1.0-0"
   },
   {
    "text": "1.42.4-8~deb10u1"
   },
   {
    "text": "Layout and rendering of internationalized text"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpangocairo-1.0-0"
   }
  ],
  [
   {
    "text": "libpangoft2-1.0-0",
    "href": "https://packages.debian.org/en/buster/libpangoft2-1.0-0"
   },
   {
    "text": "1.42.4-8~deb10u1"
   },
   {
    "text": "Layout and rendering of internationalized text"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpangoft2-1.0-0"
   }
  ],
  [
   {
    "text": "libpcap0.8",
    "href": "https://packages.debian.org/en/buster/libpcap0.8"
   },
   {
    "text": "1.8.1-6+deb10u1"
   },
   {
    "text": "system interface for user-level packet capture"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpcap0.8"
   }
  ],
  [
   {
    "text": "libpci3",
    "href": "https://packages.debian.org/en/buster/libpci3"
   },
   {
    "text": "1:3.5.2-1"
   },
   {
    "text": "Linux PCI Utilities (shared library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpci3"
   }
  ],
  [
   {
    "text": "libpcre2-8-0",
    "href": "https://packages.debian.org/en/buster/libpcre2-8-0"
   },
   {
    "text": "10.32-5"
   },
   {
    "text": "New Perl Compatible Regular Expression Library- 8 bit runtime files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpcre2-8-0"
   }
  ],
  [
   {
    "text": "libpcre3",
    "href": "https://packages.debian.org/en/buster/libpcre3"
   },
   {
    "text": "2:8.39-12"
   },
   {
    "text": "Old Perl 5 Compatible Regular Expression Library - runtime files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpcre3"
   }
  ],
  [
   {
    "text": "libpcsclite1",
    "href": "https://packages.debian.org/en/buster/libpcsclite1"
   },
   {
    "text": "1.8.24-1"
   },
   {
    "text": "Middleware to access a smart card using PC/SC (library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpcsclite1"
   }
  ],
  [
   {
    "text": "libperl5.28",
    "href": "https://packages.debian.org/en/buster/libperl5.28"
   },
   {
    "text": "5.28.1-6+deb10u1"
   },
   {
    "text": "shared Perl library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libperl5.28"
   }
  ],
  [
   {
    "text": "libpipeline1",
    "href": "https://packages.debian.org/en/buster/libpipeline1"
   },
   {
    "text": "1.5.1-2"
   },
   {
    "text": "pipeline manipulation library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpipeline1"
   }
  ],
  [
   {
    "text": "libpixman-1-0",
    "href": "https://packages.debian.org/en/buster/libpixman-1-0"
   },
   {
    "text": "0.36.0-1+deb10u1"
   },
   {
    "text": "pixel-manipulation library for X and cairo"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpixman-1-0"
   }
  ],
  [
   {
    "text": "libpkcs11-helper1",
    "href": "https://packages.debian.org/en/buster/libpkcs11-helper1"
   },
   {
    "text": "1.25.1-1"
   },
   {
    "text": "library that simplifies the interaction with PKCS#11"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpkcs11-helper1"
   }
  ],
  [
   {
    "text": "libpng16-16",
    "href": "https://packages.debian.org/en/buster/libpng16-16"
   },
   {
    "text": "1.6.36-6"
   },
   {
    "text": "PNG library - runtime (version 1.6)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpng16-16"
   }
  ],
  [
   {
    "text": "libpopt0",
    "href": "https://packages.debian.org/en/buster/libpopt0"
   },
   {
    "text": "1.16-12"
   },
   {
    "text": "lib for parsing cmdline parameters"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpopt0"
   }
  ],
  [
   {
    "text": "libprocps7",
    "href": "https://packages.debian.org/en/buster/libprocps7"
   },
   {
    "text": "2:3.3.15-2"
   },
   {
    "text": "library for accessing process information from /proc"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libprocps7"
   }
  ],
  [
   {
    "text": "libproxy1v5",
    "href": "https://packages.debian.org/en/buster/libproxy1v5"
   },
   {
    "text": "0.4.15-5+deb10u1"
   },
   {
    "text": "automatic proxy configuration management library (shared)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libproxy1v5"
   }
  ],
  [
   {
    "text": "libpsl5",
    "href": "https://packages.debian.org/en/buster/libpsl5"
   },
   {
    "text": "0.20.2-2"
   },
   {
    "text": "Library for Public Suffix List (shared libraries)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpsl5"
   }
  ],
  [
   {
    "text": "libpython-stdlib",
    "href": "https://packages.debian.org/en/buster/libpython-stdlib"
   },
   {
    "text": "2.7.16-1"
   },
   {
    "text": "interactive high-level object-oriented language (Python2)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpython-stdlib"
   }
  ],
  [
   {
    "text": "libpython2-stdlib",
    "href": "https://packages.debian.org/en/buster/libpython2-stdlib"
   },
   {
    "text": "2.7.16-1"
   },
   {
    "text": "interactive high-level object-oriented language (Python2)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpython2-stdlib"
   }
  ],
  [
   {
    "text": "libpython2.7-minimal",
    "href": "https://packages.debian.org/en/buster/libpython2.7-minimal"
   },
   {
    "text": "2.7.16-2+deb10u1"
   },
   {
    "text": "Minimal subset of the Python language (version 2.7)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpython2.7-minimal"
   }
  ],
  [
   {
    "text": "libpython2.7-stdlib",
    "href": "https://packages.debian.org/en/buster/libpython2.7-stdlib"
   },
   {
    "text": "2.7.16-2+deb10u1"
   },
   {
    "text": "Interactive high-level object-oriented language (standard library, version 2.7)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libpython2.7-stdlib"
   }
  ],
  [
   {
    "text": "librc1",
    "href": "https://packages.debian.org/en/buster/librc1"
   },
   {
    "text": "0.40.3-1"
   },
   {
    "text": "dependency based service manager (runtime library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/librc1"
   }
  ],
  [
   {
    "text": "libreadline7",
    "href": "https://packages.debian.org/en/buster/libreadline7"
   },
   {
    "text": "7.0-5"
   },
   {
    "text": "GNU readline and history libraries, run-time libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libreadline7"
   }
  ],
  [
   {
    "text": "librest-0.7-0",
    "href": "https://packages.debian.org/en/buster/librest-0.7-0"
   },
   {
    "text": "0.8.1-1"
   },
   {
    "text": "REST service access library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/librest-0.7-0"
   }
  ],
  [
   {
    "text": "librsvg2-2",
    "href": "https://packages.debian.org/en/buster/librsvg2-2"
   },
   {
    "text": "2.44.10-2.1+deb10u3"
   },
   {
    "text": "SAX-based renderer library for SVG files (runtime)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/librsvg2-2"
   }
  ],
  [
   {
    "text": "librsvg2-common",
    "href": "https://packages.debian.org/en/buster/librsvg2-common"
   },
   {
    "text": "2.44.10-2.1+deb10u3"
   },
   {
    "text": "SAX-based renderer library for SVG files (extra runtime)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/librsvg2-common"
   }
  ],
  [
   {
    "text": "librtmp1",
    "href": "https://packages.debian.org/en/buster/librtmp1"
   },
   {
    "text": "2.4+20151223.gitfa8646d.1-2"
   },
   {
    "text": "toolkit for RTMP streams (shared library)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/librtmp1"
   }
  ],
  [
   {
    "text": "libruby2.5",
    "href": "https://packages.debian.org/en/buster/libruby2.5"
   },
   {
    "text": "2.5.5-3+deb10u4"
   },
   {
    "text": "Libraries necessary to run Ruby 2.5"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libruby2.5"
   }
  ],
  [
   {
    "text": "libsasl2-2",
    "href": "https://packages.debian.org/en/buster/libsasl2-2"
   },
   {
    "text": "2.1.27+dfsg-1+deb10u2"
   },
   {
    "text": "Cyrus SASL - authentication abstraction library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsasl2-2"
   }
  ],
  [
   {
    "text": "libsasl2-modules-db",
    "href": "https://packages.debian.org/en/buster/libsasl2-modules-db"
   },
   {
    "text": "2.1.27+dfsg-1+deb10u2"
   },
   {
    "text": "Cyrus SASL - pluggable authentication modules (DB)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsasl2-modules-db"
   }
  ],
  [
   {
    "text": "libsbc1",
    "href": "https://packages.debian.org/en/buster/libsbc1"
   },
   {
    "text": "1.4-1"
   },
   {
    "text": "Sub Band CODEC library - runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsbc1"
   }
  ],
  [
   {
    "text": "libseccomp2",
    "href": "https://packages.debian.org/en/buster/libseccomp2"
   },
   {
    "text": "2.3.3-4"
   },
   {
    "text": "high level interface to Linux seccomp filter"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libseccomp2"
   }
  ],
  [
   {
    "text": "libselinux1",
    "href": "https://packages.debian.org/en/buster/libselinux1"
   },
   {
    "text": "2.8-1+b1"
   },
   {
    "text": "SELinux runtime shared libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libselinux1"
   }
  ],
  [
   {
    "text": "libsemanage-common",
    "href": "https://packages.debian.org/en/buster/libsemanage-common"
   },
   {
    "text": "2.8-2"
   },
   {
    "text": "Common files for SELinux policy management libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsemanage-common"
   }
  ],
  [
   {
    "text": "libsemanage1",
    "href": "https://packages.debian.org/en/buster/libsemanage1"
   },
   {
    "text": "2.8-2"
   },
   {
    "text": "SELinux policy management library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsemanage1"
   }
  ],
  [
   {
    "text": "libsensors-config",
    "href": "https://packages.debian.org/en/buster/libsensors-config"
   },
   {
    "text": "1:3.5.0-3"
   },
   {
    "text": "lm-sensors configuration files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsensors-config"
   }
  ],
  [
   {
    "text": "libsensors5",
    "href": "https://packages.debian.org/en/buster/libsensors5"
   },
   {
    "text": "1:3.5.0-3"
   },
   {
    "text": "library to read temperature/voltage/fan sensors"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsensors5"
   }
  ],
  [
   {
    "text": "libsepol1",
    "href": "https://packages.debian.org/en/buster/libsepol1"
   },
   {
    "text": "2.8-1"
   },
   {
    "text": "SELinux library for manipulating binary security policies"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsepol1"
   }
  ],
  [
   {
    "text": "libsmartcols1",
    "href": "https://packages.debian.org/en/buster/libsmartcols1"
   },
   {
    "text": "2.33.1-0.1"
   },
   {
    "text": "smart column output alignment library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsmartcols1"
   }
  ],
  [
   {
    "text": "libsmi2ldbl",
    "href": "https://packages.debian.org/en/buster/libsmi2ldbl"
   },
   {
    "text": "0.4.8+dfsg2-16"
   },
   {
    "text": "library to access SMI MIB information"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsmi2ldbl"
   }
  ],
  [
   {
    "text": "libsnappy1v5",
    "href": "https://packages.debian.org/en/buster/libsnappy1v5"
   },
   {
    "text": "1.1.7-1"
   },
   {
    "text": "fast compression/decompression library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsnappy1v5"
   }
  ],
  [
   {
    "text": "libsoup-gnome2.4-1",
    "href": "https://packages.debian.org/en/buster/libsoup-gnome2.4-1"
   },
   {
    "text": "2.64.2-2"
   },
   {
    "text": "HTTP library implementation in C -- GNOME support library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsoup-gnome2.4-1"
   }
  ],
  [
   {
    "text": "libsoup2.4-1",
    "href": "https://packages.debian.org/en/buster/libsoup2.4-1"
   },
   {
    "text": "2.64.2-2"
   },
   {
    "text": "HTTP library implementation in C -- Shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsoup2.4-1"
   }
  ],
  [
   {
    "text": "libspandsp2",
    "href": "https://packages.debian.org/en/buster/libspandsp2"
   },
   {
    "text": "0.0.6+dfsg-2"
   },
   {
    "text": "Telephony signal processing library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libspandsp2"
   }
  ],
  [
   {
    "text": "libsqlite3-0",
    "href": "https://packages.debian.org/en/buster/libsqlite3-0"
   },
   {
    "text": "3.27.2-3+deb10u2"
   },
   {
    "text": "SQLite 3 shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsqlite3-0"
   }
  ],
  [
   {
    "text": "libssh-gcrypt-4",
    "href": "https://packages.debian.org/en/buster/libssh-gcrypt-4"
   },
   {
    "text": "0.8.7-1+deb10u1"
   },
   {
    "text": "tiny C SSH library (gcrypt flavor)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libssh-gcrypt-4"
   }
  ],
  [
   {
    "text": "libssh2-1",
    "href": "https://packages.debian.org/en/buster/libssh2-1"
   },
   {
    "text": "1.8.0-2.1"
   },
   {
    "text": "SSH2 client-side library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libssh2-1"
   }
  ],
  [
   {
    "text": "libssl1.1",
    "href": "https://packages.debian.org/en/buster/libssl1.1"
   },
   {
    "text": "1.1.1n-0+deb10u3"
   },
   {
    "text": "Secure Sockets Layer toolkit - shared libraries"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libssl1.1"
   }
  ],
  [
   {
    "text": "libstdc++6",
    "href": "https://packages.debian.org/en/buster/libstdc++6"
   },
   {
    "text": "8.3.0-6"
   },
   {
    "text": "GNU Standard C++ Library v3"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libstdc++6"
   }
  ],
  [
   {
    "text": "libsystemd0",
    "href": "https://packages.debian.org/en/buster/libsystemd0"
   },
   {
    "text": "241-7~deb10u8"
   },
   {
    "text": "systemd utility library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libsystemd0"
   }
  ],
  [
   {
    "text": "libtasn1-6",
    "href": "https://packages.debian.org/en/buster/libtasn1-6"
   },
   {
    "text": "4.13-3"
   },
   {
    "text": "Manage ASN.1 structures (runtime)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libtasn1-6"
   }
  ],
  [
   {
    "text": "libtext-charwidth-perl",
    "href": "https://packages.debian.org/en/buster/libtext-charwidth-perl"
   },
   {
    "text": "0.04-7.1+b1"
   },
   {
    "text": "get display widths of characters on the terminal"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libtext-charwidth-perl"
   }
  ],
  [
   {
    "text": "libtext-iconv-perl",
    "href": "https://packages.debian.org/en/buster/libtext-iconv-perl"
   },
   {
    "text": "1.7-5+b7"
   },
   {
    "text": "converts between character sets in Perl"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libtext-iconv-perl"
   }
  ],
  [
   {
    "text": "libtext-wrapi18n-perl",
    "href": "https://packages.debian.org/en/buster/libtext-wrapi18n-perl"
   },
   {
    "text": "0.06-7.1"
   },
   {
    "text": "internationalized substitute of Text::Wrap"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libtext-wrapi18n-perl"
   }
  ],
  [
   {
    "text": "libthai-data",
    "href": "https://packages.debian.org/en/buster/libthai-data"
   },
   {
    "text": "0.1.28-2"
   },
   {
    "text": "Data files for Thai language support library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libthai-data"
   }
  ],
  [
   {
    "text": "libthai0",
    "href": "https://packages.debian.org/en/buster/libthai0"
   },
   {
    "text": "0.1.28-2"
   },
   {
    "text": "Thai language support library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libthai0"
   }
  ],
  [
   {
    "text": "libtiff5",
    "href": "https://packages.debian.org/en/buster/libtiff5"
   },
   {
    "text": "4.1.0+git191117-2~deb10u4"
   },
   {
    "text": "Tag Image File Format (TIFF) library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libtiff5"
   }
  ],
  [
   {
    "text": "libtinfo6",
    "href": "https://packages.debian.org/en/buster/libtinfo6"
   },
   {
    "text": "6.1+20181013-2+deb10u3"
   },
   {
    "text": "shared low-level terminfo library for terminal handling"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libtinfo6"
   }
  ],
  [
   {
    "text": "libuchardet0",
    "href": "https://packages.debian.org/en/buster/libuchardet0"
   },
   {
    "text": "0.0.6-3"
   },
   {
    "text": "universal charset detection library - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libuchardet0"
   }
  ],
  [
   {
    "text": "libudev1",
    "href": "https://packages.debian.org/en/buster/libudev1"
   },
   {
    "text": "241-7~deb10u8"
   },
   {
    "text": "libudev shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libudev1"
   }
  ],
  [
   {
    "text": "libunistring2",
    "href": "https://packages.debian.org/en/buster/libunistring2"
   },
   {
    "text": "0.9.10-1"
   },
   {
    "text": "Unicode string library for C"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libunistring2"
   }
  ],
  [
   {
    "text": "libusb-1.0-0",
    "href": "https://packages.debian.org/en/buster/libusb-1.0-0"
   },
   {
    "text": "2:1.0.22-2"
   },
   {
    "text": "userspace USB programming library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libusb-1.0-0"
   }
  ],
  [
   {
    "text": "libuuid1",
    "href": "https://packages.debian.org/en/buster/libuuid1"
   },
   {
    "text": "2.33.1-0.1"
   },
   {
    "text": "Universally Unique ID library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libuuid1"
   }
  ],
  [
   {
    "text": "libwayland-client0",
    "href": "https://packages.debian.org/en/buster/libwayland-client0"
   },
   {
    "text": "1.16.0-1"
   },
   {
    "text": "wayland compositor infrastructure - client library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libwayland-client0"
   }
  ],
  [
   {
    "text": "libwayland-cursor0",
    "href": "https://packages.debian.org/en/buster/libwayland-cursor0"
   },
   {
    "text": "1.16.0-1"
   },
   {
    "text": "wayland compositor infrastructure - cursor library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libwayland-cursor0"
   }
  ],
  [
   {
    "text": "libwayland-egl1",
    "href": "https://packages.debian.org/en/buster/libwayland-egl1"
   },
   {
    "text": "1.16.0-1"
   },
   {
    "text": "wayland compositor infrastructure - EGL library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libwayland-egl1"
   }
  ],
  [
   {
    "text": "libwebp6",
    "href": "https://packages.debian.org/en/buster/libwebp6"
   },
   {
    "text": "0.6.1-2+deb10u1"
   },
   {
    "text": "Lossy compression of digital photographic images."
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libwebp6"
   }
  ],
  [
   {
    "text": "libwireshark-data",
    "href": "https://packages.debian.org/en/buster/libwireshark-data"
   },
   {
    "text": "2.6.20-0+deb10u4"
   },
   {
    "text": "network packet dissection library -- data files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libwireshark-data"
   }
  ],
  [
   {
    "text": "libwireshark11",
    "href": "https://packages.debian.org/en/buster/libwireshark11"
   },
   {
    "text": "2.6.20-0+deb10u4"
   },
   {
    "text": "network packet dissection library -- shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libwireshark11"
   }
  ],
  [
   {
    "text": "libwiretap8",
    "href": "https://packages.debian.org/en/buster/libwiretap8"
   },
   {
    "text": "2.6.20-0+deb10u4"
   },
   {
    "text": "network packet capture library -- shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libwiretap8"
   }
  ],
  [
   {
    "text": "libwrap0",
    "href": "https://packages.debian.org/en/buster/libwrap0"
   },
   {
    "text": "7.6.q-28"
   },
   {
    "text": "Wietse Venema's TCP wrappers library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libwrap0"
   }
  ],
  [
   {
    "text": "libwscodecs2",
    "href": "https://packages.debian.org/en/buster/libwscodecs2"
   },
   {
    "text": "2.6.20-0+deb10u4"
   },
   {
    "text": "network packet dissection codecs library -- shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libwscodecs2"
   }
  ],
  [
   {
    "text": "libwsutil9",
    "href": "https://packages.debian.org/en/buster/libwsutil9"
   },
   {
    "text": "2.6.20-0+deb10u4"
   },
   {
    "text": "network packet dissection utilities library -- shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libwsutil9"
   }
  ],
  [
   {
    "text": "libx11-6",
    "href": "https://packages.debian.org/en/buster/libx11-6"
   },
   {
    "text": "2:1.6.7-1+deb10u2"
   },
   {
    "text": "X11 client-side library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libx11-6"
   }
  ],
  [
   {
    "text": "libx11-data",
    "href": "https://packages.debian.org/en/buster/libx11-data"
   },
   {
    "text": "2:1.6.7-1+deb10u2"
   },
   {
    "text": "X11 client-side library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libx11-data"
   }
  ],
  [
   {
    "text": "libx11-xcb1",
    "href": "https://packages.debian.org/en/buster/libx11-xcb1"
   },
   {
    "text": "2:1.6.7-1+deb10u2"
   },
   {
    "text": "Xlib/XCB interface library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libx11-xcb1"
   }
  ],
  [
   {
    "text": "libxau6",
    "href": "https://packages.debian.org/en/buster/libxau6"
   },
   {
    "text": "1:1.0.8-1+b2"
   },
   {
    "text": "X11 authorisation library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxau6"
   }
  ],
  [
   {
    "text": "libxcb-dri2-0",
    "href": "https://packages.debian.org/en/buster/libxcb-dri2-0"
   },
   {
    "text": "1.13.1-2"
   },
   {
    "text": "X C Binding, dri2 extension"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxcb-dri2-0"
   }
  ],
  [
   {
    "text": "libxcb-dri3-0",
    "href": "https://packages.debian.org/en/buster/libxcb-dri3-0"
   },
   {
    "text": "1.13.1-2"
   },
   {
    "text": "X C Binding, dri3 extension"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxcb-dri3-0"
   }
  ],
  [
   {
    "text": "libxcb-glx0",
    "href": "https://packages.debian.org/en/buster/libxcb-glx0"
   },
   {
    "text": "1.13.1-2"
   },
   {
    "text": "X C Binding, glx extension"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxcb-glx0"
   }
  ],
  [
   {
    "text": "libxcb-present0",
    "href": "https://packages.debian.org/en/buster/libxcb-present0"
   },
   {
    "text": "1.13.1-2"
   },
   {
    "text": "X C Binding, present extension"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxcb-present0"
   }
  ],
  [
   {
    "text": "libxcb-render0",
    "href": "https://packages.debian.org/en/buster/libxcb-render0"
   },
   {
    "text": "1.13.1-2"
   },
   {
    "text": "X C Binding, render extension"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxcb-render0"
   }
  ],
  [
   {
    "text": "libxcb-shm0",
    "href": "https://packages.debian.org/en/buster/libxcb-shm0"
   },
   {
    "text": "1.13.1-2"
   },
   {
    "text": "X C Binding, shm extension"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxcb-shm0"
   }
  ],
  [
   {
    "text": "libxcb-sync1",
    "href": "https://packages.debian.org/en/buster/libxcb-sync1"
   },
   {
    "text": "1.13.1-2"
   },
   {
    "text": "X C Binding, sync extension"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxcb-sync1"
   }
  ],
  [
   {
    "text": "libxcb1",
    "href": "https://packages.debian.org/en/buster/libxcb1"
   },
   {
    "text": "1.13.1-2"
   },
   {
    "text": "X C Binding"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxcb1"
   }
  ],
  [
   {
    "text": "libxcomposite1",
    "href": "https://packages.debian.org/en/buster/libxcomposite1"
   },
   {
    "text": "1:0.4.4-2"
   },
   {
    "text": "X11 Composite extension library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxcomposite1"
   }
  ],
  [
   {
    "text": "libxcursor1",
    "href": "https://packages.debian.org/en/buster/libxcursor1"
   },
   {
    "text": "1:1.1.15-2"
   },
   {
    "text": "X cursor management library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxcursor1"
   }
  ],
  [
   {
    "text": "libxdamage1",
    "href": "https://packages.debian.org/en/buster/libxdamage1"
   },
   {
    "text": "1:1.1.4-3+b3"
   },
   {
    "text": "X11 damaged region extension library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxdamage1"
   }
  ],
  [
   {
    "text": "libxdmcp6",
    "href": "https://packages.debian.org/en/buster/libxdmcp6"
   },
   {
    "text": "1:1.1.2-3"
   },
   {
    "text": "X11 Display Manager Control Protocol library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxdmcp6"
   }
  ],
  [
   {
    "text": "libxext6",
    "href": "https://packages.debian.org/en/buster/libxext6"
   },
   {
    "text": "2:1.3.3-1+b2"
   },
   {
    "text": "X11 miscellaneous extension library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxext6"
   }
  ],
  [
   {
    "text": "libxfixes3",
    "href": "https://packages.debian.org/en/buster/libxfixes3"
   },
   {
    "text": "1:5.0.3-1"
   },
   {
    "text": "X11 miscellaneous 'fixes' extension library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxfixes3"
   }
  ],
  [
   {
    "text": "libxi6",
    "href": "https://packages.debian.org/en/buster/libxi6"
   },
   {
    "text": "2:1.7.9-1"
   },
   {
    "text": "X11 Input extension library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxi6"
   }
  ],
  [
   {
    "text": "libxinerama1",
    "href": "https://packages.debian.org/en/buster/libxinerama1"
   },
   {
    "text": "2:1.1.4-2"
   },
   {
    "text": "X11 Xinerama extension library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxinerama1"
   }
  ],
  [
   {
    "text": "libxkbcommon0",
    "href": "https://packages.debian.org/en/buster/libxkbcommon0"
   },
   {
    "text": "0.8.2-1"
   },
   {
    "text": "library interface to the XKB compiler - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxkbcommon0"
   }
  ],
  [
   {
    "text": "libxml2",
    "href": "https://packages.debian.org/en/buster/libxml2"
   },
   {
    "text": "2.9.4+dfsg1-7+deb10u5"
   },
   {
    "text": "GNOME XML library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxml2"
   }
  ],
  [
   {
    "text": "libxrandr2",
    "href": "https://packages.debian.org/en/buster/libxrandr2"
   },
   {
    "text": "2:1.5.1-1"
   },
   {
    "text": "X11 RandR extension library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxrandr2"
   }
  ],
  [
   {
    "text": "libxrender1",
    "href": "https://packages.debian.org/en/buster/libxrender1"
   },
   {
    "text": "1:0.9.10-1"
   },
   {
    "text": "X Rendering Extension client library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxrender1"
   }
  ],
  [
   {
    "text": "libxshmfence1",
    "href": "https://packages.debian.org/en/buster/libxshmfence1"
   },
   {
    "text": "1.3-1"
   },
   {
    "text": "X shared memory fences - shared library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxshmfence1"
   }
  ],
  [
   {
    "text": "libxtables12",
    "href": "https://packages.debian.org/en/buster/libxtables12"
   },
   {
    "text": "1.8.2-4"
   },
   {
    "text": "netfilter xtables library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxtables12"
   }
  ],
  [
   {
    "text": "libxtst6",
    "href": "https://packages.debian.org/en/buster/libxtst6"
   },
   {
    "text": "2:1.2.3-1"
   },
   {
    "text": "X11 Testing -- Record extension library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxtst6"
   }
  ],
  [
   {
    "text": "libxxf86vm1",
    "href": "https://packages.debian.org/en/buster/libxxf86vm1"
   },
   {
    "text": "1:1.1.4-1+b2"
   },
   {
    "text": "X11 XFree86 video mode extension library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libxxf86vm1"
   }
  ],
  [
   {
    "text": "libyaml-0-2",
    "href": "https://packages.debian.org/en/buster/libyaml-0-2"
   },
   {
    "text": "0.2.1-1"
   },
   {
    "text": "Fast YAML 1.1 parser and emitter library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libyaml-0-2"
   }
  ],
  [
   {
    "text": "libzstd1",
    "href": "https://packages.debian.org/en/buster/libzstd1"
   },
   {
    "text": "1.3.8+dfsg-3+deb10u2"
   },
   {
    "text": "fast lossless compression algorithm"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/libzstd1"
   }
  ],
  [
   {
    "text": "locales",
    "href": "https://packages.debian.org/en/buster/locales"
   },
   {
    "text": "2.28-10+deb10u2"
   },
   {
    "text": "GNU C Library: National Language (locale) data [support]"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/locales"
   }
  ],
  [
   {
    "text": "login",
    "href": "https://packages.debian.org/en/buster/login"
   },
   {
    "text": "1:4.5-1.1"
   },
   {
    "text": "system login tools"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/login"
   }
  ],
  [
   {
    "text": "logrotate",
    "href": "https://packages.debian.org/en/buster/logrotate"
   },
   {
    "text": "3.14.0-4"
   },
   {
    "text": "Log rotation utility"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/logrotate"
   }
  ],
  [
   {
    "text": "lsb-base",
    "href": "https://packages.debian.org/en/buster/lsb-base"
   },
   {
    "text": "10.2019051400"
   },
   {
    "text": "Linux Standard Base init script functionality"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/lsb-base"
   }
  ],
  [
   {
    "text": "lua-bitop",
    "href": "https://packages.debian.org/en/buster/lua-bitop"
   },
   {
    "text": "1.0.2-5"
   },
   {
    "text": "fast bit manipulation library for the Lua language"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/lua-bitop"
   }
  ],
  [
   {
    "text": "lua-cjson",
    "href": "https://packages.debian.org/en/buster/lua-cjson"
   },
   {
    "text": "2.1.0+dfsg-2.1"
   },
   {
    "text": "JSON parser/encoder for Lua"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/lua-cjson"
   }
  ],
  [
   {
    "text": "man-db",
    "href": "https://packages.debian.org/en/buster/man-db"
   },
   {
    "text": "2.8.5-2"
   },
   {
    "text": "on-line manual pager"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/man-db"
   }
  ],
  [
   {
    "text": "manpages",
    "href": "https://packages.debian.org/en/buster/manpages"
   },
   {
    "text": "4.16-2"
   },
   {
    "text": "Manual pages about using a GNU/Linux system"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/manpages"
   }
  ],
  [
   {
    "text": "mawk",
    "href": "https://packages.debian.org/en/buster/mawk"
   },
   {
    "text": "1.3.3-17+b3"
   },
   {
    "text": "a pattern scanning and text processing language"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/mawk"
   }
  ],
  [
   {
    "text": "mime-support",
    "href": "https://packages.debian.org/en/buster/mime-support"
   },
   {
    "text": "3.62"
   },
   {
    "text": "MIME files 'mime.types' & 'mailcap', and support programs"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/mime-support"
   }
  ],
  [
   {
    "text": "mount",
    "href": "https://packages.debian.org/en/buster/mount"
   },
   {
    "text": "2.33.1-0.1"
   },
   {
    "text": "tools for mounting and manipulating filesystems"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/mount"
   }
  ],
  [
   {
    "text": "nano",
    "href": "https://packages.debian.org/en/buster/nano"
   },
   {
    "text": "3.2-3"
   },
   {
    "text": "small, friendly text editor inspired by Pico"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/nano"
   }
  ],
  [
   {
    "text": "ncurses-base",
    "href": "https://packages.debian.org/en/buster/ncurses-base"
   },
   {
    "text": "6.1+20181013-2+deb10u3"
   },
   {
    "text": "basic terminal type definitions"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ncurses-base"
   }
  ],
  [
   {
    "text": "ncurses-bin",
    "href": "https://packages.debian.org/en/buster/ncurses-bin"
   },
   {
    "text": "6.1+20181013-2+deb10u3"
   },
   {
    "text": "terminal-related programs and man pages"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ncurses-bin"
   }
  ],
  [
   {
    "text": "ncurses-term",
    "href": "https://packages.debian.org/en/buster/ncurses-term"
   },
   {
    "text": "6.1+20181013-2+deb10u3"
   },
   {
    "text": "additional terminal type definitions"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ncurses-term"
   }
  ],
  [
   {
    "text": "net-tools",
    "href": "https://packages.debian.org/en/buster/net-tools"
   },
   {
    "text": "1.60+git20180626.aebd88e-1"
   },
   {
    "text": "NET-3 networking toolkit"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/net-tools"
   }
  ],
  [
   {
    "text": "netbase",
    "href": "https://packages.debian.org/en/buster/netbase"
   },
   {
    "text": "5.6"
   },
   {
    "text": "Basic TCP/IP networking system"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/netbase"
   }
  ],
  [
   {
    "text": "netcat",
    "href": "https://packages.debian.org/en/buster/netcat"
   },
   {
    "text": "1.10-41.1"
   },
   {
    "text": "TCP/IP swiss army knife -- transitional package"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/netcat"
   }
  ],
  [
   {
    "text": "netcat-openbsd",
    "href": "https://packages.debian.org/en/buster/netcat-openbsd"
   },
   {
    "text": "1.195-2"
   },
   {
    "text": "TCP/IP swiss army knife"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/netcat-openbsd"
   }
  ],
  [
   {
    "text": "netcat-traditional",
    "href": "https://packages.debian.org/en/buster/netcat-traditional"
   },
   {
    "text": "1.10-41.1"
   },
   {
    "text": "TCP/IP swiss army knife"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/netcat-traditional"
   }
  ],
  [
   {
    "text": "netfilter-persistent",
    "href": "https://packages.debian.org/en/buster/netfilter-persistent"
   },
   {
    "text": "1.0.11+deb10u1"
   },
   {
    "text": "boot-time loader for netfilter configuration"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/netfilter-persistent"
   }
  ],
  [
   {
    "text": "netscript-2.4",
    "href": "https://packages.debian.org/en/buster/netscript-2.4"
   },
   {
    "text": "5.5.3"
   },
   {
    "text": "Linux 2.4/2.6/3.x router/firewall/VM host network config system."
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/netscript-2.4"
   }
  ],
  [
   {
    "text": "openjdk-11-jdk",
    "href": "https://packages.debian.org/en/buster/openjdk-11-jdk"
   },
   {
    "text": "11.0.16+8-1~deb10u1"
   },
   {
    "text": "OpenJDK Development Kit (JDK)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/openjdk-11-jdk"
   }
  ],
  [
   {
    "text": "openjdk-11-jdk-headless",
    "href": "https://packages.debian.org/en/buster/openjdk-11-jdk-headless"
   },
   {
    "text": "11.0.16+8-1~deb10u1"
   },
   {
    "text": "OpenJDK Development Kit (JDK) (headless)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/openjdk-11-jdk-headless"
   }
  ],
  [
   {
    "text": "openjdk-11-jre",
    "href": "https://packages.debian.org/en/buster/openjdk-11-jre"
   },
   {
    "text": "11.0.16+8-1~deb10u1"
   },
   {
    "text": "OpenJDK Java runtime, using Hotspot JIT"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/openjdk-11-jre"
   }
  ],
  [
   {
    "text": "openjdk-11-jre-headless",
    "href": "https://packages.debian.org/en/buster/openjdk-11-jre-headless"
   },
   {
    "text": "11.0.16+8-1~deb10u1"
   },
   {
    "text": "OpenJDK Java runtime, using Hotspot JIT (headless)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/openjdk-11-jre-headless"
   }
  ],
  [
   {
    "text": "openrc",
    "href": "https://packages.debian.org/en/buster/openrc"
   },
   {
    "text": "0.40.3-1"
   },
   {
    "text": "dependency based service manager (runlevel change mechanism)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/openrc"
   }
  ],
  [
   {
    "text": "openssh-client",
    "href": "https://packages.debian.org/en/buster/openssh-client"
   },
   {
    "text": "1:7.9p1-10+deb10u2"
   },
   {
    "text": "secure shell (SSH) client, for secure access to remote machines"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/openssh-client"
   }
  ],
  [
   {
    "text": "openssh-server",
    "href": "https://packages.debian.org/en/buster/openssh-server"
   },
   {
    "text": "1:7.9p1-10+deb10u2"
   },
   {
    "text": "secure shell (SSH) server, for secure access from remote machines"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/openssh-server"
   }
  ],
  [
   {
    "text": "openssh-sftp-server",
    "href": "https://packages.debian.org/en/buster/openssh-sftp-server"
   },
   {
    "text": "1:7.9p1-10+deb10u2"
   },
   {
    "text": "secure shell (SSH) sftp server module, for SFTP access from remote machines"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/openssh-sftp-server"
   }
  ],
  [
   {
    "text": "openssl",
    "href": "https://packages.debian.org/en/buster/openssl"
   },
   {
    "text": "1.1.1n-0+deb10u3"
   },
   {
    "text": "Secure Sockets Layer toolkit - cryptographic utility"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/openssl"
   }
  ],
  [
   {
    "text": "openvpn",
    "href": "https://packages.debian.org/en/buster/openvpn"
   },
   {
    "text": "2.4.7-1+deb10u1"
   },
   {
    "text": "virtual private network daemon"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/openvpn"
   }
  ],
  [
   {
    "text": "passwd",
    "href": "https://packages.debian.org/en/buster/passwd"
   },
   {
    "text": "1:4.5-1.1"
   },
   {
    "text": "change and administer password and group data"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/passwd"
   }
  ],
  [
   {
    "text": "paxctld",
    "href": "https://packages.debian.org/en/buster/paxctld"
   },
   {
    "text": "1.2.1-1"
   },
   {
    "text": "Daemon to automatically set appropriate PaX flags"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/paxctld"
   }
  ],
  [
   {
    "text": "pciutils",
    "href": "https://packages.debian.org/en/buster/pciutils"
   },
   {
    "text": "1:3.5.2-1"
   },
   {
    "text": "Linux PCI Utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/pciutils"
   }
  ],
  [
   {
    "text": "perl",
    "href": "https://packages.debian.org/en/buster/perl"
   },
   {
    "text": "5.28.1-6+deb10u1"
   },
   {
    "text": "Larry Wall's Practical Extraction and Report Language"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/perl"
   }
  ],
  [
   {
    "text": "perl-base",
    "href": "https://packages.debian.org/en/buster/perl-base"
   },
   {
    "text": "5.28.1-6+deb10u1"
   },
   {
    "text": "minimal Perl system"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/perl-base"
   }
  ],
  [
   {
    "text": "perl-modules-5.28",
    "href": "https://packages.debian.org/en/buster/perl-modules-5.28"
   },
   {
    "text": "5.28.1-6+deb10u1"
   },
   {
    "text": "Core Perl modules"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/perl-modules-5.28"
   }
  ],
  [
   {
    "text": "procps",
    "href": "https://packages.debian.org/en/buster/procps"
   },
   {
    "text": "2:3.3.15-2"
   },
   {
    "text": "/proc file system utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/procps"
   }
  ],
  [
   {
    "text": "python",
    "href": "https://packages.debian.org/en/buster/python"
   },
   {
    "text": "2.7.16-1"
   },
   {
    "text": "interactive high-level object-oriented language (Python2 version)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/python"
   }
  ],
  [
   {
    "text": "python-argcomplete",
    "href": "https://packages.debian.org/en/buster/python-argcomplete"
   },
   {
    "text": "1.8.1-1"
   },
   {
    "text": "bash tab completion for argparse"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/python-argcomplete"
   }
  ],
  [
   {
    "text": "python-ipaddr",
    "href": "https://packages.debian.org/en/buster/python-ipaddr"
   },
   {
    "text": "2.2.0-2"
   },
   {
    "text": "Python module for working with IP addresses, both IPv4 and IPv6"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/python-ipaddr"
   }
  ],
  [
   {
    "text": "python-minimal",
    "href": "https://packages.debian.org/en/buster/python-minimal"
   },
   {
    "text": "2.7.16-1"
   },
   {
    "text": "minimal subset of the Python2 language"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/python-minimal"
   }
  ],
  [
   {
    "text": "python2",
    "href": "https://packages.debian.org/en/buster/python2"
   },
   {
    "text": "2.7.16-1"
   },
   {
    "text": "interactive high-level object-oriented language (Python2 version)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/python2"
   }
  ],
  [
   {
    "text": "python2-minimal",
    "href": "https://packages.debian.org/en/buster/python2-minimal"
   },
   {
    "text": "2.7.16-1"
   },
   {
    "text": "minimal subset of the Python2 language"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/python2-minimal"
   }
  ],
  [
   {
    "text": "python2.7",
    "href": "https://packages.debian.org/en/buster/python2.7"
   },
   {
    "text": "2.7.16-2+deb10u1"
   },
   {
    "text": "Interactive high-level object-oriented language (version 2.7)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/python2.7"
   }
  ],
  [
   {
    "text": "python2.7-minimal",
    "href": "https://packages.debian.org/en/buster/python2.7-minimal"
   },
   {
    "text": "2.7.16-2+deb10u1"
   },
   {
    "text": "Minimal subset of the Python language (version 2.7)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/python2.7-minimal"
   }
  ],
  [
   {
    "text": "rake",
    "href": "https://packages.debian.org/en/buster/rake"
   },
   {
    "text": "12.3.1-3+deb10u1"
   },
   {
    "text": "ruby make-like utility"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/rake"
   }
  ],
  [
   {
    "text": "readline-common",
    "href": "https://packages.debian.org/en/buster/readline-common"
   },
   {
    "text": "7.0-5"
   },
   {
    "text": "GNU readline and history libraries, common files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/readline-common"
   }
  ],
  [
   {
    "text": "redis-server",
    "href": "https://packages.debian.org/en/buster/redis-server"
   },
   {
    "text": "5:5.0.14-1+deb10u2"
   },
   {
    "text": "Persistent key-value database with network interface"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/redis-server"
   }
  ],
  [
   {
    "text": "redis-tools",
    "href": "https://packages.debian.org/en/buster/redis-tools"
   },
   {
    "text": "5:5.0.14-1+deb10u2"
   },
   {
    "text": "Persistent key-value database with network interface (client)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/redis-tools"
   }
  ],
  [
   {
    "text": "redsocks",
    "href": "https://packages.debian.org/en/buster/redsocks"
   },
   {
    "text": "0.5-2"
   },
   {
    "text": "arbitrary TCP connection redirector to a SOCKS or HTTPS proxy server"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/redsocks"
   }
  ],
  [
   {
    "text": "rsync",
    "href": "https://packages.debian.org/en/buster/rsync"
   },
   {
    "text": "3.1.3-6"
   },
   {
    "text": "fast, versatile, remote (and local) file-copying tool"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/rsync"
   }
  ],
  [
   {
    "text": "rsyslog",
    "href": "https://packages.debian.org/en/buster/rsyslog"
   },
   {
    "text": "8.1901.0-1+deb10u2"
   },
   {
    "text": "reliable system and kernel logging daemon"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/rsyslog"
   }
  ],
  [
   {
    "text": "ruby",
    "href": "https://packages.debian.org/en/buster/ruby"
   },
   {
    "text": "1:2.5.1"
   },
   {
    "text": "Interpreter of object-oriented scripting language Ruby (default version)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby"
   }
  ],
  [
   {
    "text": "ruby-bundler",
    "href": "https://packages.debian.org/en/buster/ruby-bundler"
   },
   {
    "text": "1.17.3-3+deb10u1"
   },
   {
    "text": "Manage Ruby application dependencies (runtime)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby-bundler"
   }
  ],
  [
   {
    "text": "ruby-did-you-mean",
    "href": "https://packages.debian.org/en/buster/ruby-did-you-mean"
   },
   {
    "text": "1.2.1-1"
   },
   {
    "text": "smart error messages for Ruby > 2.3"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby-did-you-mean"
   }
  ],
  [
   {
    "text": "ruby-minitest",
    "href": "https://packages.debian.org/en/buster/ruby-minitest"
   },
   {
    "text": "5.11.3-1"
   },
   {
    "text": "Ruby test tools supporting TDD, BDD, mocking, and benchmarking"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby-minitest"
   }
  ],
  [
   {
    "text": "ruby-molinillo",
    "href": "https://packages.debian.org/en/buster/ruby-molinillo"
   },
   {
    "text": "0.6.4-1"
   },
   {
    "text": "generic dependency resolution algorithm"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby-molinillo"
   }
  ],
  [
   {
    "text": "ruby-net-http-persistent",
    "href": "https://packages.debian.org/en/buster/ruby-net-http-persistent"
   },
   {
    "text": "2.9.4-2"
   },
   {
    "text": "Manages persistent connections using Net::HTTP"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby-net-http-persistent"
   }
  ],
  [
   {
    "text": "ruby-net-telnet",
    "href": "https://packages.debian.org/en/buster/ruby-net-telnet"
   },
   {
    "text": "0.1.1-2"
   },
   {
    "text": "telnet client library"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby-net-telnet"
   }
  ],
  [
   {
    "text": "ruby-power-assert",
    "href": "https://packages.debian.org/en/buster/ruby-power-assert"
   },
   {
    "text": "1.1.1-1"
   },
   {
    "text": "library showing values of variables and method calls in an expression"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby-power-assert"
   }
  ],
  [
   {
    "text": "ruby-test-unit",
    "href": "https://packages.debian.org/en/buster/ruby-test-unit"
   },
   {
    "text": "3.2.8-1"
   },
   {
    "text": "unit testing framework for Ruby"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby-test-unit"
   }
  ],
  [
   {
    "text": "ruby-thor",
    "href": "https://packages.debian.org/en/buster/ruby-thor"
   },
   {
    "text": "0.19.4-1"
   },
   {
    "text": "Ruby scripting framework"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby-thor"
   }
  ],
  [
   {
    "text": "ruby-xmlrpc",
    "href": "https://packages.debian.org/en/buster/ruby-xmlrpc"
   },
   {
    "text": "0.3.0-2"
   },
   {
    "text": "XMLRPC library for Ruby"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby-xmlrpc"
   }
  ],
  [
   {
    "text": "ruby2.5",
    "href": "https://packages.debian.org/en/buster/ruby2.5"
   },
   {
    "text": "2.5.5-3+deb10u4"
   },
   {
    "text": "Interpreter of object-oriented scripting language Ruby"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ruby2.5"
   }
  ],
  [
   {
    "text": "rubygems-integration",
    "href": "https://packages.debian.org/en/buster/rubygems-integration"
   },
   {
    "text": "1.11+deb10u1"
   },
   {
    "text": "integration of Debian Ruby packages with Rubygems"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/rubygems-integration"
   }
  ],
  [
   {
    "text": "runit",
    "href": "https://packages.debian.org/en/buster/runit"
   },
   {
    "text": "2.1.2-25"
   },
   {
    "text": "system-wide service supervision"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/runit"
   }
  ],
  [
   {
    "text": "runit-helper",
    "href": "https://packages.debian.org/en/buster/runit-helper"
   },
   {
    "text": "2.8.6"
   },
   {
    "text": "dh-runit implementation detail"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/runit-helper"
   }
  ],
  [
   {
    "text": "runit-init",
    "href": "https://packages.debian.org/en/buster/runit-init"
   },
   {
    "text": "2.1.2-25"
   },
   {
    "text": "system-wide service supervision (as init system)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/runit-init"
   }
  ],
  [
   {
    "text": "sed",
    "href": "https://packages.debian.org/en/buster/sed"
   },
   {
    "text": "4.7-1"
   },
   {
    "text": "GNU stream editor for filtering/transforming text"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/sed"
   }
  ],
  [
   {
    "text": "sensible-utils",
    "href": "https://packages.debian.org/en/buster/sensible-utils"
   },
   {
    "text": "0.0.12"
   },
   {
    "text": "Utilities for sensible alternative selection"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/sensible-utils"
   }
  ],
  [
   {
    "text": "shared-mime-info",
    "href": "https://packages.debian.org/en/buster/shared-mime-info"
   },
   {
    "text": "1.10-1"
   },
   {
    "text": "FreeDesktop.org shared MIME database and spec"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/shared-mime-info"
   }
  ],
  [
   {
    "text": "squid-langpack",
    "href": "https://packages.debian.org/en/buster/squid-langpack"
   },
   {
    "text": "20190110-1"
   },
   {
    "text": "Localized error pages for Squid"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/squid-langpack"
   }
  ],
  [
   {
    "text": "ssh",
    "href": "https://packages.debian.org/en/buster/ssh"
   },
   {
    "text": "1:7.9p1-10+deb10u2"
   },
   {
    "text": "secure shell client and server (metapackage)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ssh"
   }
  ],
  [
   {
    "text": "startpar",
    "href": "https://packages.debian.org/en/buster/startpar"
   },
   {
    "text": "0.61-1"
   },
   {
    "text": "run processes in parallel and multiplex their output"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/startpar"
   }
  ],
  [
   {
    "text": "sudo",
    "href": "https://packages.debian.org/en/buster/sudo"
   },
   {
    "text": "1.8.27-1+deb10u4"
   },
   {
    "text": "Provide limited super user privileges to specific users"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/sudo"
   }
  ],
  [
   {
    "text": "sudo-ldap",
    "href": "https://packages.debian.org/en/buster/sudo-ldap"
   },
   {
    "text": "1.8.27-1+deb10u4"
   },
   {
    "text": "Provide limited super user privileges to specific users"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/sudo-ldap"
   }
  ],
  [
   {
    "text": "sysstat",
    "href": "https://packages.debian.org/en/buster/sysstat"
   },
   {
    "text": "12.0.3-2+deb10u1"
   },
   {
    "text": "system performance tools for Linux"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/sysstat"
   }
  ],
  [
   {
    "text": "systemd",
    "href": "https://packages.debian.org/en/buster/systemd"
   },
   {
    "text": "241-7~deb10u8"
   },
   {
    "text": "system and service manager"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/systemd"
   }
  ],
  [
   {
    "text": "systemd-sysv",
    "href": "https://packages.debian.org/en/buster/systemd-sysv"
   },
   {
    "text": "241-7~deb10u8"
   },
   {
    "text": "system and service manager - SysV links"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/systemd-sysv"
   }
  ],
  [
   {
    "text": "sysuser-helper",
    "href": "https://packages.debian.org/en/buster/sysuser-helper"
   },
   {
    "text": "1.3.3"
   },
   {
    "text": "dh-sysuser implementation detail"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/sysuser-helper"
   }
  ],
  [
   {
    "text": "sysv-rc",
    "href": "https://packages.debian.org/en/buster/sysv-rc"
   },
   {
    "text": "2.93-8"
   },
   {
    "text": "System-V-like runlevel change mechanism"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/sysv-rc"
   }
  ],
  [
   {
    "text": "sysvinit-core",
    "href": "https://packages.debian.org/en/buster/sysvinit-core"
   },
   {
    "text": "2.93-8"
   },
   {
    "text": "System-V-like init utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/sysvinit-core"
   }
  ],
  [
   {
    "text": "sysvinit-utils",
    "href": "https://packages.debian.org/en/buster/sysvinit-utils"
   },
   {
    "text": "2.93-8"
   },
   {
    "text": "System-V-like utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/sysvinit-utils"
   }
  ],
  [
   {
    "text": "tar",
    "href": "https://packages.debian.org/en/buster/tar"
   },
   {
    "text": "1.30+dfsg-6"
   },
   {
    "text": "GNU version of the tar archiving utility"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/tar"
   }
  ],
  [
   {
    "text": "tor",
    "href": "https://packages.debian.org/en/buster/tor"
   },
   {
    "text": "0.3.5.16-1"
   },
   {
    "text": "anonymizing overlay network for TCP"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/tor"
   }
  ],
  [
   {
    "text": "tor-geoipdb",
    "href": "https://packages.debian.org/en/buster/tor-geoipdb"
   },
   {
    "text": "0.3.5.16-1"
   },
   {
    "text": "GeoIP database for Tor"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/tor-geoipdb"
   }
  ],
  [
   {
    "text": "traceroute",
    "href": "https://packages.debian.org/en/buster/traceroute"
   },
   {
    "text": "1:2.1.0-2"
   },
   {
    "text": "Traces the route taken by packets over an IPv4/IPv6 network"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/traceroute"
   }
  ],
  [
   {
    "text": "tshark",
    "href": "https://packages.debian.org/en/buster/tshark"
   },
   {
    "text": "2.6.20-0+deb10u4"
   },
   {
    "text": "network traffic analyzer - console version"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/tshark"
   }
  ],
  [
   {
    "text": "ttf-bitstream-vera",
    "href": "https://packages.debian.org/en/buster/ttf-bitstream-vera"
   },
   {
    "text": "1.10-8"
   },
   {
    "text": "The Bitstream Vera family of free TrueType fonts"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ttf-bitstream-vera"
   }
  ],
  [
   {
    "text": "tzdata",
    "href": "https://packages.debian.org/en/buster/tzdata"
   },
   {
    "text": "2021a-0+deb10u8"
   },
   {
    "text": "time zone and daylight-saving time data"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/tzdata"
   }
  ],
  [
   {
    "text": "ucf",
    "href": "https://packages.debian.org/en/buster/ucf"
   },
   {
    "text": "3.0038+nmu1"
   },
   {
    "text": "Update Configuration File(s): preserve user changes to config files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/ucf"
   }
  ],
  [
   {
    "text": "udev",
    "href": "https://packages.debian.org/en/buster/udev"
   },
   {
    "text": "241-7~deb10u8"
   },
   {
    "text": "/dev/ and hotplug management daemon"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/udev"
   }
  ],
  [
   {
    "text": "usb.ids",
    "href": "https://packages.debian.org/en/buster/usb.ids"
   },
   {
    "text": "2019.07.27-0+deb10u1"
   },
   {
    "text": "USB ID Repository"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/usb.ids"
   }
  ],
  [
   {
    "text": "usbutils",
    "href": "https://packages.debian.org/en/buster/usbutils"
   },
   {
    "text": "1:010-3"
   },
   {
    "text": "Linux USB utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/usbutils"
   }
  ],
  [
   {
    "text": "util-linux",
    "href": "https://packages.debian.org/en/buster/util-linux"
   },
   {
    "text": "2.33.1-0.1"
   },
   {
    "text": "miscellaneous system utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/util-linux"
   }
  ],
  [
   {
    "text": "vim-common",
    "href": "https://packages.debian.org/en/buster/vim-common"
   },
   {
    "text": "2:8.1.0875-5+deb10u4"
   },
   {
    "text": "Vi IMproved - Common files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/vim-common"
   }
  ],
  [
   {
    "text": "vim-tiny",
    "href": "https://packages.debian.org/en/buster/vim-tiny"
   },
   {
    "text": "2:8.1.0875-5+deb10u4"
   },
   {
    "text": "Vi IMproved - enhanced vi editor - compact version"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/vim-tiny"
   }
  ],
  [
   {
    "text": "wget",
    "href": "https://packages.debian.org/en/buster/wget"
   },
   {
    "text": "1.20.1-1.1"
   },
   {
    "text": "retrieves files from the web"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/wget"
   }
  ],
  [
   {
    "text": "wireless-tools",
    "href": "https://packages.debian.org/en/buster/wireless-tools"
   },
   {
    "text": "30~pre9-13"
   },
   {
    "text": "Tools for manipulating Linux Wireless Extensions"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/wireless-tools"
   }
  ],
  [
   {
    "text": "wireshark-common",
    "href": "https://packages.debian.org/en/buster/wireshark-common"
   },
   {
    "text": "2.6.20-0+deb10u4"
   },
   {
    "text": "network traffic analyzer - common files"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/wireshark-common"
   }
  ],
  [
   {
    "text": "wpasupplicant",
    "href": "https://packages.debian.org/en/buster/wpasupplicant"
   },
   {
    "text": "2:2.7+git20190128+0c1e29f-6+deb10u3"
   },
   {
    "text": "client support for WPA and WPA2 (IEEE 802.11i)"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/wpasupplicant"
   }
  ],
  [
   {
    "text": "x11-common",
    "href": "https://packages.debian.org/en/buster/x11-common"
   },
   {
    "text": "1:7.7+19"
   },
   {
    "text": "X Window System (X.Org) infrastructure"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/x11-common"
   }
  ],
  [
   {
    "text": "xkb-data",
    "href": "https://packages.debian.org/en/buster/xkb-data"
   },
   {
    "text": "2.26-2"
   },
   {
    "text": "X Keyboard Extension (XKB) configuration data"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/xkb-data"
   }
  ],
  [
   {
    "text": "xxd",
    "href": "https://packages.debian.org/en/buster/xxd"
   },
   {
    "text": "2:8.1.0875-5+deb10u4"
   },
   {
    "text": "tool to make (or reverse) a hex dump"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/xxd"
   }
  ],
  [
   {
    "text": "xz-utils",
    "href": "https://packages.debian.org/en/buster/xz-utils"
   },
   {
    "text": "5.2.4-1+deb10u1"
   },
   {
    "text": "XZ-format compression utilities"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/xz-utils"
   }
  ],
  [
   {
    "text": "zlib1g",
    "href": "https://packages.debian.org/en/buster/zlib1g"
   },
   {
    "text": "1:1.2.11.dfsg-1+deb10u2"
   },
   {
    "text": "compression library - runtime"
   },
   {
    "text": "see: Copyright File",
    "href": "https://packages.debian.org/en/buster/zlib1g"
   }
  ]
 ]
};
