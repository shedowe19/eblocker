#!/usr/bin/env python3
"""Lightweight UPnP IGD emulator for the eBlocker router-UPnP lab.

Implements SSDP discovery, device/service descriptors and the SOAP actions of
WANIPConnection:1 and WANCommonInterfaceConfig:1. Every SSDP datagram and SOAP
call is logged as JSON lines; a small /_lab control API lets the test script
inspect state, preset mappings, or simulate IGD faults.
"""

import argparse
import email.utils
import http.server
import json
import os
import socket
import struct
import sys
import threading
import time
import urllib.parse
import xml.etree.ElementTree as ET
from datetime import datetime, timezone

SERVER = "Debian/12 UPnP/1.1 eBlockerLabIGD/1.0"
SSDP_ADDR = "239.255.255.250"
SSDP_PORT = 1900
EXTERNAL_IP = "198.51.100.10"

ERRORS = {
    401: "Invalid Action",
    402: "Invalid Args",
    501: "Action Failed",
    713: "SpecifiedArrayIndexInvalid",
    714: "NoSuchEntryInArray",
    718: "ConflictInMappingEntry",
}

STATE = None


def utcnow():
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


class LabState:
    def __init__(self, log_path, text_path):
        self.lock = threading.RLock()
        self.mode = "normal"
        self.reject_code = 501
        self.mappings = {}
        self.counters = {}
        self.log_path = log_path
        self.text_path = text_path
        os.makedirs(os.path.dirname(log_path), exist_ok=True)
        os.makedirs(os.path.dirname(text_path), exist_ok=True)
        self.log_fh = open(log_path, "a", buffering=1, encoding="utf-8")
        self.text_fh = open(text_path, "a", buffering=1, encoding="utf-8")

    def log(self, event, **fields):
        rec = {"ts": utcnow(), "event": event}
        rec.update(fields)
        line = json.dumps(rec, sort_keys=True)
        with self.lock:
            self.log_fh.write(line + "\n")
            self.text_fh.write(f"{rec['ts']} {event} {json.dumps(fields, sort_keys=True)}\n")

    def count(self, name):
        with self.lock:
            self.counters[name] = self.counters.get(name, 0) + 1

    def snapshot(self):
        with self.lock:
            return {
                "mode": self.mode,
                "rejectCode": self.reject_code,
                "mappings": list(self.mappings.values()),
                "counters": dict(self.counters),
            }


def mapping_key(remote_host, external_port, protocol):
    return (remote_host or "", int(external_port), (protocol or "").upper())


def mapping_dict(m):
    return {
        "remoteHost": m["remoteHost"],
        "externalPort": m["externalPort"],
        "protocol": m["protocol"],
        "internalPort": m["internalPort"],
        "internalClient": m["internalClient"],
        "enabled": bool(m["enabled"]),
        "description": m["description"],
        "leaseDuration": m["leaseDuration"],
    }


def desc_xml(base):
    return f"""<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <URLBase>{base}/</URLBase>
  <device>
    <deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType>
    <friendlyName>eBlocker Lab UPnP IGD</friendlyName>
    <manufacturer>eBlocker Lab</manufacturer>
    <manufacturerURL>https://eblocker.org/</manufacturerURL>
    <modelDescription>Emulated UPnP IGD for verification</modelDescription>
    <modelName>LabIGD</modelName>
    <modelNumber>1</modelNumber>
    <modelURL>https://eblocker.org/</modelURL>
    <serialNumber>0001</serialNumber>
    <UDN>{STATE.udn}</UDN>
    <deviceList>
      <device>
        <deviceType>urn:schemas-upnp-org:device:WANDevice:1</deviceType>
        <friendlyName>WANDevice</friendlyName>
        <manufacturer>eBlocker Lab</manufacturer>
        <manufacturerURL>https://eblocker.org/</manufacturerURL>
        <modelDescription>WAN Device</modelDescription>
        <modelName>WANDevice</modelName>
        <modelNumber>1</modelNumber>
        <modelURL>https://eblocker.org/</modelURL>
        <UDN>{STATE.udn[:-1]}2</UDN>
        <serviceList>
          <service>
            <serviceType>urn:schemas-upnp-org:service:WANCommonInterfaceConfig:1</serviceType>
            <serviceId>urn:upnp-org:serviceId:WANCommonIFC1</serviceId>
            <SCPDURL>/WANCommonInterfaceConfig.xml</SCPDURL>
            <controlURL>/ctl/WANCommonIFC</controlURL>
            <eventSubURL>/evt/WANCommonIFC</eventSubURL>
          </service>
        </serviceList>
        <deviceList>
          <device>
            <deviceType>urn:schemas-upnp-org:device:WANConnectionDevice:1</deviceType>
            <friendlyName>WANConnectionDevice</friendlyName>
            <manufacturer>eBlocker Lab</manufacturer>
            <manufacturerURL>https://eblocker.org/</manufacturerURL>
            <modelDescription>WAN Connection Device</modelDescription>
            <modelName>WANConnectionDevice</modelName>
            <modelNumber>1</modelNumber>
            <modelURL>https://eblocker.org/</modelURL>
            <UDN>{STATE.udn[:-1]}3</UDN>
            <serviceList>
              <service>
                <serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType>
                <serviceId>urn:upnp-org:serviceId:WANIPConn1</serviceId>
                <SCPDURL>/WANIPConnection.xml</SCPDURL>
                <controlURL>/ctl/IPConn</controlURL>
                <eventSubURL>/evt/IPConn</eventSubURL>
              </service>
            </serviceList>
          </device>
        </deviceList>
      </device>
    </deviceList>
  </device>
</root>
"""


def scpd_wanip():
    return """<?xml version="1.0"?>
<scpd xmlns="urn:schemas-upnp-org:service-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <actionList>
    <action><name>AddPortMapping</name><argumentList>
      <argument><name>NewRemoteHost</name><direction>in</direction><relatedStateVariable>RemoteHost</relatedStateVariable></argument>
      <argument><name>NewExternalPort</name><direction>in</direction><relatedStateVariable>ExternalPort</relatedStateVariable></argument>
      <argument><name>NewProtocol</name><direction>in</direction><relatedStateVariable>PortMappingProtocol</relatedStateVariable></argument>
      <argument><name>NewInternalPort</name><direction>in</direction><relatedStateVariable>InternalPort</relatedStateVariable></argument>
      <argument><name>NewInternalClient</name><direction>in</direction><relatedStateVariable>InternalClient</relatedStateVariable></argument>
      <argument><name>NewEnabled</name><direction>in</direction><relatedStateVariable>PortMappingEnabled</relatedStateVariable></argument>
      <argument><name>NewPortMappingDescription</name><direction>in</direction><relatedStateVariable>PortMappingDescription</relatedStateVariable></argument>
      <argument><name>NewLeaseDuration</name><direction>in</direction><relatedStateVariable>PortMappingLeaseDuration</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>DeletePortMapping</name><argumentList>
      <argument><name>NewRemoteHost</name><direction>in</direction><relatedStateVariable>RemoteHost</relatedStateVariable></argument>
      <argument><name>NewExternalPort</name><direction>in</direction><relatedStateVariable>ExternalPort</relatedStateVariable></argument>
      <argument><name>NewProtocol</name><direction>in</direction><relatedStateVariable>PortMappingProtocol</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetExternalIPAddress</name><argumentList>
      <argument><name>NewExternalIPAddress</name><direction>out</direction><relatedStateVariable>ExternalIPAddress</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetGenericPortMappingEntry</name><argumentList>
      <argument><name>NewPortMappingIndex</name><direction>in</direction><relatedStateVariable>PortMappingNumberOfEntries</relatedStateVariable></argument>
      <argument><name>NewRemoteHost</name><direction>out</direction><relatedStateVariable>RemoteHost</relatedStateVariable></argument>
      <argument><name>NewExternalPort</name><direction>out</direction><relatedStateVariable>ExternalPort</relatedStateVariable></argument>
      <argument><name>NewProtocol</name><direction>out</direction><relatedStateVariable>PortMappingProtocol</relatedStateVariable></argument>
      <argument><name>NewInternalPort</name><direction>out</direction><relatedStateVariable>InternalPort</relatedStateVariable></argument>
      <argument><name>NewInternalClient</name><direction>out</direction><relatedStateVariable>InternalClient</relatedStateVariable></argument>
      <argument><name>NewEnabled</name><direction>out</direction><relatedStateVariable>PortMappingEnabled</relatedStateVariable></argument>
      <argument><name>NewPortMappingDescription</name><direction>out</direction><relatedStateVariable>PortMappingDescription</relatedStateVariable></argument>
      <argument><name>NewLeaseDuration</name><direction>out</direction><relatedStateVariable>PortMappingLeaseDuration</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetSpecificPortMappingEntry</name><argumentList>
      <argument><name>NewRemoteHost</name><direction>in</direction><relatedStateVariable>RemoteHost</relatedStateVariable></argument>
      <argument><name>NewExternalPort</name><direction>in</direction><relatedStateVariable>ExternalPort</relatedStateVariable></argument>
      <argument><name>NewProtocol</name><direction>in</direction><relatedStateVariable>PortMappingProtocol</relatedStateVariable></argument>
      <argument><name>NewInternalPort</name><direction>out</direction><relatedStateVariable>InternalPort</relatedStateVariable></argument>
      <argument><name>NewInternalClient</name><direction>out</direction><relatedStateVariable>InternalClient</relatedStateVariable></argument>
      <argument><name>NewEnabled</name><direction>out</direction><relatedStateVariable>PortMappingEnabled</relatedStateVariable></argument>
      <argument><name>NewPortMappingDescription</name><direction>out</direction><relatedStateVariable>PortMappingDescription</relatedStateVariable></argument>
      <argument><name>NewLeaseDuration</name><direction>out</direction><relatedStateVariable>PortMappingLeaseDuration</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetStatusInfo</name><argumentList>
      <argument><name>NewConnectionStatus</name><direction>out</direction><relatedStateVariable>ConnectionStatus</relatedStateVariable></argument>
      <argument><name>NewLastConnectionError</name><direction>out</direction><relatedStateVariable>LastConnectionError</relatedStateVariable></argument>
      <argument><name>NewUptime</name><direction>out</direction><relatedStateVariable>Uptime</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetConnectionTypeInfo</name><argumentList>
      <argument><name>NewConnectionType</name><direction>out</direction><relatedStateVariable>ConnectionType</relatedStateVariable></argument>
      <argument><name>NewPossibleConnectionTypes</name><direction>out</direction><relatedStateVariable>PossibleConnectionTypes</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetNATRSIPStatus</name><argumentList>
      <argument><name>NewRSIPAvailable</name><direction>out</direction><relatedStateVariable>RSIPAvailable</relatedStateVariable></argument>
      <argument><name>NewNATEnabled</name><direction>out</direction><relatedStateVariable>NATEnabled</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>ForceTermination</name></action>
    <action><name>RequestConnection</name></action>
  </actionList>
  <serviceStateTable>
    <stateVariable sendEvents="no"><name>RemoteHost</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>ExternalPort</name><dataType>ui2</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PortMappingProtocol</name><dataType>string</dataType><allowedValueList><allowedValue>TCP</allowedValue><allowedValue>UDP</allowedValue></allowedValueList></stateVariable>
    <stateVariable sendEvents="no"><name>InternalPort</name><dataType>ui2</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>InternalClient</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PortMappingEnabled</name><dataType>boolean</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PortMappingDescription</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PortMappingLeaseDuration</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PortMappingNumberOfEntries</name><dataType>ui2</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>ExternalIPAddress</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>ConnectionStatus</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>LastConnectionError</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>Uptime</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>ConnectionType</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PossibleConnectionTypes</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>RSIPAvailable</name><dataType>boolean</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>NATEnabled</name><dataType>boolean</dataType></stateVariable>
  </serviceStateTable>
</scpd>
"""


def scpd_wancommon():
    return """<?xml version="1.0"?>
<scpd xmlns="urn:schemas-upnp-org:service-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <actionList>
    <action><name>GetCommonLinkProperties</name><argumentList>
      <argument><name>NewWANAccessType</name><direction>out</direction><relatedStateVariable>WANAccessType</relatedStateVariable></argument>
      <argument><name>NewLayer1UpstreamMaxBitRate</name><direction>out</direction><relatedStateVariable>Layer1UpstreamMaxBitRate</relatedStateVariable></argument>
      <argument><name>NewLayer1DownstreamMaxBitRate</name><direction>out</direction><relatedStateVariable>Layer1DownstreamMaxBitRate</relatedStateVariable></argument>
      <argument><name>NewPhysicalLinkStatus</name><direction>out</direction><relatedStateVariable>PhysicalLinkStatus</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetTotalBytesSent</name><argumentList>
      <argument><name>NewTotalBytesSent</name><direction>out</direction><relatedStateVariable>TotalBytesSent</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetTotalBytesReceived</name><argumentList>
      <argument><name>NewTotalBytesReceived</name><direction>out</direction><relatedStateVariable>TotalBytesReceived</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetTotalPacketsSent</name><argumentList>
      <argument><name>NewTotalPacketsSent</name><direction>out</direction><relatedStateVariable>TotalPacketsSent</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetTotalPacketsReceived</name><argumentList>
      <argument><name>NewTotalPacketsReceived</name><direction>out</direction><relatedStateVariable>TotalPacketsReceived</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetEnabledForInternet</name><argumentList>
      <argument><name>NewEnabledForInternet</name><direction>out</direction><relatedStateVariable>EnabledForInternet</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>SetEnabledForInternet</name><argumentList>
      <argument><name>NewEnabledForInternet</name><direction>in</direction><relatedStateVariable>EnabledForInternet</relatedStateVariable></argument>
    </argumentList></action>
  </actionList>
  <serviceStateTable>
    <stateVariable sendEvents="no"><name>WANAccessType</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>Layer1UpstreamMaxBitRate</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>Layer1DownstreamMaxBitRate</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PhysicalLinkStatus</name><dataType>string</dataType><allowedValueList><allowedValue>Up</allowedValue><allowedValue>Down</allowedValue><allowedValue>Initializing</allowedValue><allowedValue>Unavailable</allowedValue></allowedValueList></stateVariable>
    <stateVariable sendEvents="no"><name>TotalBytesSent</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>TotalBytesReceived</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>TotalPacketsSent</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>TotalPacketsReceived</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>EnabledForInternet</name><dataType>boolean</dataType></stateVariable>
  </serviceStateTable>
</scpd>
"""


class SoapError(Exception):
    def __init__(self, code):
        super().__init__(ERRORS.get(code, "Error"))
        self.code = code
        self.description = ERRORS.get(code, "Error")


def local_name(tag):
    return tag.rsplit("}", 1)[-1]


def soap_response(service_type, action, out_args=None):
    args = ""
    for name, value in (out_args or {}).items():
        args += f"<{name}>{xml_escape(value)}</{name}>"
    return (
        '<?xml version="1.0"?>'
        '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
        's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">'
        f'<s:Body><u:{action}Response xmlns:u="{service_type}">{args}'
        f"</u:{action}Response></s:Body></s:Envelope>"
    )


def soap_fault(code, description):
    return (
        '<?xml version="1.0"?>'
        '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
        's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">'
        "<s:Body><s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring>"
        '<detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0">'
        f"<errorCode>{code}</errorCode><errorDescription>{xml_escape(description)}</errorDescription>"
        "</UPnPError></detail></s:Fault></s:Body></s:Envelope>"
    )


def xml_escape(value):
    s = "" if value is None else str(value)
    return (s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace('"', "&quot;").replace("'", "&apos;"))


def parse_bool(value):
    return str(value).strip().lower() in ("1", "true", "yes", "on")


def parse_soap_action(header, body):
    action = None
    service_type = None
    if header:
        raw = header.strip().strip('"')
        if "#" in raw:
            service_type, action = raw.split("#", 1)
        else:
            action = raw
    if body:
        try:
            root = ET.fromstring(body)
        except ET.ParseError:
            root = None
        if root is not None:
            body_el = None
            for child in root:
                if local_name(child.tag) == "Body":
                    body_el = child
                    break
            if body_el is not None:
                action_el = None
                for child in body_el:
                    if local_name(child.tag) != "Fault":
                        action_el = child
                        break
                if action_el is not None:
                    if action is None:
                        action = local_name(action_el.tag)
                    args = {}
                    for child in action_el:
                        args[local_name(child.tag)] = (child.text or "").strip()
                    return action, service_type, args
                fault = body_el.find("{*}Fault")
                if fault is not None:
                    return "Fault", service_type, {}
    return action, service_type, {}


def dispatch_wanip(action, args):
    st = STATE
    if action == "AddPortMapping":
        remote_host = args.get("NewRemoteHost", "")
        ext_port = int(args.get("NewExternalPort", "0") or 0)
        protocol = args.get("NewProtocol", "").upper()
        int_port = int(args.get("NewInternalPort", "0") or 0)
        internal_client = args.get("NewInternalClient", "")
        enabled = parse_bool(args.get("NewEnabled", "1"))
        description = args.get("NewPortMappingDescription", "")
        lease = int(args.get("NewLeaseDuration", "0") or 0)
        if st.mode == "reject-add":
            raise SoapError(st.reject_code)
        if st.mode == "conflict-add" or protocol not in ("TCP", "UDP") or not (1 <= ext_port <= 65535) or not (1 <= int_port <= 65535):
            raise SoapError(718 if st.mode == "conflict-add" else 402)
        key = mapping_key(remote_host, ext_port, protocol)
        with st.lock:
            existing = st.mappings.get(key)
            if existing and (existing["internalClient"] != internal_client or existing["internalPort"] != int_port):
                raise SoapError(718)
            st.mappings[key] = {
                "remoteHost": remote_host or "",
                "externalPort": ext_port,
                "protocol": protocol,
                "internalPort": int_port,
                "internalClient": internal_client,
                "enabled": enabled,
                "description": description,
                "leaseDuration": lease,
            }
        return None
    if action == "DeletePortMapping":
        remote_host = args.get("NewRemoteHost", "")
        ext_port = int(args.get("NewExternalPort", "0") or 0)
        protocol = args.get("NewProtocol", "").upper()
        if st.mode == "reject-delete":
            raise SoapError(st.reject_code)
        key = mapping_key(remote_host, ext_port, protocol)
        with st.lock:
            if key not in st.mappings:
                raise SoapError(714)
            del st.mappings[key]
        return None
    if action == "GetGenericPortMappingEntry":
        index = int(args.get("NewPortMappingIndex", "0") or 0)
        with st.lock:
            values = [mapping_dict(m) for m in st.mappings.values()]
        if index < 0 or index >= len(values):
            raise SoapError(713)
        m = values[index]
        return {
            "NewRemoteHost": m["remoteHost"],
            "NewExternalPort": str(m["externalPort"]),
            "NewProtocol": m["protocol"],
            "NewInternalPort": str(m["internalPort"]),
            "NewInternalClient": m["internalClient"],
            "NewEnabled": "1" if m["enabled"] else "0",
            "NewPortMappingDescription": m["description"],
            "NewLeaseDuration": str(m["leaseDuration"]),
        }
    if action == "GetSpecificPortMappingEntry":
        key = mapping_key(args.get("NewRemoteHost", ""), args.get("NewExternalPort", "0"),
                          args.get("NewProtocol", ""))
        with st.lock:
            m = st.mappings.get(key)
            if not m:
                raise SoapError(714)
            m = mapping_dict(m)
        return {
            "NewInternalPort": str(m["internalPort"]),
            "NewInternalClient": m["internalClient"],
            "NewEnabled": "1" if m["enabled"] else "0",
            "NewPortMappingDescription": m["description"],
            "NewLeaseDuration": str(m["leaseDuration"]),
        }
    if action == "GetExternalIPAddress":
        return {"NewExternalIPAddress": EXTERNAL_IP}
    if action == "GetStatusInfo":
        return {"NewConnectionStatus": "Connected", "NewLastConnectionError": "ERROR_NONE", "NewUptime": "12345"}
    if action == "GetConnectionTypeInfo":
        return {"NewConnectionType": "IP_Routed", "NewPossibleConnectionTypes": "IP_Routed"}
    if action == "GetNATRSIPStatus":
        return {"NewRSIPAvailable": "0", "NewNATEnabled": "1"}
    if action in ("ForceTermination", "RequestConnection"):
        return None
    raise SoapError(401)


def dispatch_wancommon(action, args):
    if action == "GetCommonLinkProperties":
        return {
            "NewWANAccessType": "Ethernet",
            "NewLayer1UpstreamMaxBitRate": "100000000",
            "NewLayer1DownstreamMaxBitRate": "1000000000",
            "NewPhysicalLinkStatus": "Up",
        }
    if action == "GetTotalBytesSent":
        return {"NewTotalBytesSent": "0"}
    if action == "GetTotalBytesReceived":
        return {"NewTotalBytesReceived": "0"}
    if action == "GetTotalPacketsSent":
        return {"NewTotalPacketsSent": "0"}
    if action == "GetTotalPacketsReceived":
        return {"NewTotalPacketsReceived": "0"}
    if action == "GetEnabledForInternet":
        return {"NewEnabledForInternet": "1"}
    if action == "SetEnabledForInternet":
        return None
    raise SoapError(401)


class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "eBlockerLabIGD/1.0"
    sys_version = ""

    def log_message(self, fmt, *args):
        pass

    def _send(self, code, content_type, body, extra_headers=None):
        data = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Server", SERVER)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("EXT", "")
        for k, v in (extra_headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if data:
            self.wfile.write(data)

    def do_GET(self):
        STATE.log("http", method="GET", path=self.path, peer=self.client_address[0])
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        base = f"http://{STATE.listen}:{STATE.port}"
        if path == "/rootDesc.xml":
            self._send(200, 'text/xml; charset="utf-8"', desc_xml(base))
        elif path == "/WANIPConnection.xml":
            self._send(200, 'text/xml; charset="utf-8"', scpd_wanip())
        elif path == "/WANCommonInterfaceConfig.xml":
            self._send(200, 'text/xml; charset="utf-8"', scpd_wancommon())
        elif path == "/_lab/state":
            self._send_control(200, STATE.snapshot())
        else:
            self._send(404, "text/plain; charset=utf-8", "not found\n")

    def _send_control(self, code, obj):
        self._send(code, "application/json", json.dumps(obj, sort_keys=True) + "\n")

    def do_HEAD(self):
        STATE.log("http", method="HEAD", path=self.path, peer=self.client_address[0])
        parsed = urllib.parse.urlparse(self.path)
        base = f"http://{STATE.listen}:{STATE.port}"
        paths = {
            "/rootDesc.xml": desc_xml(base),
            "/WANIPConnection.xml": scpd_wanip(),
            "/WANCommonInterfaceConfig.xml": scpd_wancommon(),
        }
        if parsed.path in paths:
            data = paths[parsed.path].encode("utf-8")
            self.send_response(200)
            self.send_header("Server", SERVER)
            self.send_header("Content-Type", 'text/xml; charset="utf-8"')
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
        else:
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()

    def do_SUBSCRIBE(self):
        STATE.log("http", method="SUBSCRIBE", path=self.path, peer=self.client_address[0],
                  callback=self.headers.get("CALLBACK"), nt=self.headers.get("NT"))
        sid = f"uuid:eb0c1ab0-0000-4000-8000-{int(time.time()) % 1000000000:09d}"
        self._send(200, "text/plain; charset=utf-8", "", {
            "SID": sid,
            "TIMEOUT": "Second-1800",
        })

    def do_UNSUBSCRIBE(self):
        STATE.log("http", method="UNSUBSCRIBE", path=self.path, peer=self.client_address[0])
        self._send(200, "text/plain; charset=utf-8", "")

    def do_NOTIFY(self):
        STATE.log("http", method="NOTIFY", path=self.path, peer=self.client_address[0])
        self._send(200, "text/plain; charset=utf-8", "")

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0") or 0)
        body = self.rfile.read(length).decode("utf-8", "replace") if length else ""
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        peer = self.client_address[0]
        if path.startswith("/_lab/"):
            self.handle_control(path, parsed.query, body, peer)
            return
        soap_header = self.headers.get("SOAPACTION", "")
        action, service_type, args = parse_soap_action(soap_header, body)
        STATE.log("http", method="POST", path=path, peer=peer, action=action,
                  service=service_type, soapaction=soap_header)
        if path == "/ctl/IPConn":
            default_service = "urn:schemas-upnp-org:service:WANIPConnection:1"
            dispatcher = dispatch_wanip
        elif path == "/ctl/WANCommonIFC":
            default_service = "urn:schemas-upnp-org:service:WANCommonInterfaceConfig:1"
            dispatcher = dispatch_wancommon
        else:
            self._send(404, "text/plain; charset=utf-8", "not found\n")
            return
        if service_type is None:
            service_type = default_service
        STATE.count(f"soap:{action}")
        try:
            out_args = dispatcher(action, args)
            STATE.log("soap", action=action, service=service_type, args=args, result="ok",
                      outputs=out_args or {})
            payload = soap_response(service_type, action, out_args)
            self._send(200, 'text/xml; charset="utf-8"', payload, {"EXT": ""})
        except SoapError as e:
            STATE.count(f"soap_error:{action}:{e.code}")
            STATE.log("soap", action=action, service=service_type, args=args, result="error",
                      errorCode=e.code, errorDescription=e.description)
            payload = soap_fault(e.code, e.description)
            self._send(500, 'text/xml; charset="utf-8"', payload)
        except Exception as e:
            STATE.log("soap", action=action, service=service_type, args=args, result="exception",
                      error=repr(e))
            payload = soap_fault(501, "Action Failed")
            self._send(500, 'text/xml; charset="utf-8"', payload)

    def handle_control(self, path, query, body, peer):
        st = STATE
        if path == "/_lab/mode":
            q = urllib.parse.parse_qs(query)
            data = {}
            if body.strip():
                try:
                    data = json.loads(body)
                except json.JSONDecodeError:
                    data = {}
            mode = (q.get("mode") or [data.get("mode")])[0]
            code = (q.get("code") or [data.get("code")])[0]
            with st.lock:
                if mode:
                    st.mode = str(mode)
                    if code:
                        st.reject_code = int(code)
                    else:
                        st.reject_code = 718 if st.mode == "conflict-add" else 501
            st.log("control", path=path, peer=peer, mode=st.mode, rejectCode=st.reject_code)
            self._send_control(200, st.snapshot())
            return
        if path == "/_lab/preset":
            q = urllib.parse.parse_qs(query)
            data = {}
            if body.strip():
                try:
                    data = json.loads(body)
                except json.JSONDecodeError:
                    data = {}
            def pick(name, default):
                return (q.get(name) or [data.get(name, default)])[0]
            try:
                ext_port = int(pick("port", "1194"))
                proto = str(pick("protocol", "UDP")).upper()
                int_port = int(pick("internalPort", str(ext_port)))
                remote_host = str(pick("remoteHost", ""))
                m = {
                    "remoteHost": remote_host,
                    "externalPort": ext_port,
                    "protocol": proto,
                    "internalPort": int_port,
                    "internalClient": str(pick("internalClient", "192.168.77.99")),
                    "enabled": parse_bool(pick("enabled", "1")),
                    "description": str(pick("description", "preset")),
                    "leaseDuration": int(pick("lease", "0")),
                }
                with st.lock:
                    st.mappings[mapping_key(remote_host, ext_port, proto)] = m
                st.log("control", path=path, peer=peer, mapping=mapping_dict(m))
                self._send_control(200, st.snapshot())
            except Exception as e:
                self._send_control(400, {"error": str(e)})
            return
        if path == "/_lab/delete":
            q = urllib.parse.parse_qs(query)
            remote_host = (q.get("remoteHost") or [""])[0]
            ext_port = (q.get("port") or ["1194"])[0]
            proto = (q.get("protocol") or ["UDP"])[0].upper()
            with st.lock:
                existed = st.mappings.pop(mapping_key(remote_host, ext_port, proto), None) is not None
            st.log("control", path=path, peer=peer, deleted=existed, port=ext_port, protocol=proto)
            self._send_control(200, st.snapshot())
            return
        if path == "/_lab/clear":
            with st.lock:
                st.mode = "normal"
                st.reject_code = 501
                st.mappings.clear()
            st.log("control", path=path, peer=peer, cleared=True)
            self._send_control(200, st.snapshot())
            return
        self._send_control(404, {"error": "unknown control path"})


def ssdp_response(location, st, usn, date):
    return (
        "HTTP/1.1 200 OK\r\n"
        "CACHE-CONTROL: max-age=1800\r\n"
        f"DATE: {date}\r\n"
        "EXT:\r\n"
        f"LOCATION: {location}\r\n"
        f"SERVER: {SERVER}\r\n"
        f"ST: {st}\r\n"
        f"USN: {usn}\r\n"
        "BOOTID.UPNP.ORG: 1\r\n"
        "CONFIGID.UPNP.ORG: 1\r\n"
        "Content-Length: 0\r\n"
        "\r\n"
    )


def ssdp_loop(listen, ifname, port, udn):
    location = f"http://{listen}:{port}/rootDesc.xml"
    ifindex = socket.if_nametoindex(ifname)
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind(("", SSDP_PORT))
    mreqn = struct.pack("4s4si", socket.inet_aton(SSDP_ADDR), socket.inet_aton(listen), ifindex)
    sock.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, mreqn)
    sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, mreqn)
    sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 2)
    sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_LOOP, 0)
    STATE.log("ssdp", phase="bind", listen=listen, ifname=ifname, ifindex=ifindex, port=SSDP_PORT)

    def send_alive():
        date = email.utils.formatdate(usegmt=True)
        targets = [
            ("upnp:rootdevice", f"{udn}::upnp:rootdevice"),
            ("urn:schemas-upnp-org:device:InternetGatewayDevice:1",
             f"{udn}::urn:schemas-upnp-org:device:InternetGatewayDevice:1"),
            (udn, udn),
        ]
        for _ in range(2):
            for nt, usn in targets:
                msg = (
                    "NOTIFY * HTTP/1.1\r\n"
                    "HOST: 239.255.255.250:1900\r\n"
                    "CACHE-CONTROL: max-age=1800\r\n"
                    f"LOCATION: {location}\r\n"
                    f"NT: {nt}\r\n"
                    "NTS: ssdp:alive\r\n"
                    f"SERVER: {SERVER}\r\n"
                    f"USN: {usn}\r\n"
                    "BOOTID.UPNP.ORG: 1\r\n"
                    "CONFIGID.UPNP.ORG: 1\r\n"
                    "\r\n"
                )
                try:
                    sock.sendto(msg.encode("utf-8"), (SSDP_ADDR, SSDP_PORT))
                except OSError as e:
                    STATE.log("ssdp", phase="notify-error", error=repr(e))
            time.sleep(0.1)
        STATE.log("ssdp", phase="notify-alive", ip=listen)

    send_alive()

    while True:
        try:
            data, addr = sock.recvfrom(65535)
        except OSError as e:
            STATE.log("ssdp", phase="recv-error", error=repr(e))
            time.sleep(1)
            continue
        text = data.decode("utf-8", "replace")
        if not text.startswith("M-SEARCH"):
            continue
        headers = {}
        for line in text.split("\r\n")[1:]:
            if ":" in line:
                k, v = line.split(":", 1)
                headers[k.strip().lower()] = v.strip()
        st = headers.get("st", "")
        if STATE.mode == "ssdp-off":
            STATE.log("ssdp", phase="m-search", peer=f"{addr[0]}:{addr[1]}", st=st, ignored="ssdp-off")
            continue
        STATE.log("ssdp", phase="m-search", peer=f"{addr[0]}:{addr[1]}", st=st,
                  man=headers.get("man", ""), mx=headers.get("mx", ""))
        targets = []
        if st in ("ssdp:all", "upnp:rootdevice"):
            targets.append(("upnp:rootdevice", f"{udn}::upnp:rootdevice"))
        if st in ("ssdp:all", "urn:schemas-upnp-org:device:InternetGatewayDevice:1"):
            targets.append(("urn:schemas-upnp-org:device:InternetGatewayDevice:1",
                            f"{udn}::urn:schemas-upnp-org:device:InternetGatewayDevice:1"))
        if st == "ssdp:all":
            targets.append((udn, udn))
        elif st == udn:
            targets.append((udn, udn))
        if not targets:
            STATE.log("ssdp", phase="ignore", peer=f"{addr[0]}:{addr[1]}", st=st)
            continue
        date = email.utils.formatdate(usegmt=True)
        for tst, usn in targets:
            msg = ssdp_response(location, tst, usn, date)
            try:
                sock.sendto(msg.encode("utf-8"), addr)
                STATE.log("ssdp", phase="response", to=f"{addr[0]}:{addr[1]}", st=tst, usn=usn,
                          location=location)
            except OSError as e:
                STATE.log("ssdp", phase="send-error", to=f"{addr[0]}:{addr[1]}", error=repr(e))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--listen", required=True)
    parser.add_argument("--http-port", type=int, default=5000)
    parser.add_argument("--ifname", required=True)
    parser.add_argument("--udn", required=True)
    parser.add_argument("--log", required=True)
    parser.add_argument("--log-text", required=True)
    args = parser.parse_args()

    global STATE
    STATE = LabState(args.log, args.log_text)
    STATE.listen = args.listen
    STATE.port = args.http_port
    STATE.udn = args.udn
    STATE.log("start", listen=args.listen, httpPort=args.http_port, ifname=args.ifname, udn=args.udn)

    ssdp_thread = threading.Thread(target=ssdp_loop, args=(args.listen, args.ifname, args.http_port, args.udn),
                                   daemon=True)
    ssdp_thread.start()
    server = http.server.ThreadingHTTPServer((args.listen, args.http_port), Handler)
    STATE.log("http-listening", address=f"{args.listen}:{args.http_port}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        STATE.log("stop")


if __name__ == "__main__":
    main()
