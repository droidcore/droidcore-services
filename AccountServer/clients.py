"""Identify the calling client for rate limits and same-origin checks."""
import ipaddress
from urllib.parse import urlsplit

from flask import request

CLIENT_HEADER = 'X-DroidCore-Client-IP'


def _address(value):
    try:
        return ipaddress.ip_address(value.strip())
    except ValueError:
        return None


def client_bucket():
    """Return one rate-limit key per network client.

    The service listens on loopback behind two trusted routes. Caddy always
    sets X-Forwarded-For itself, so when that header exists it decides. The
    BinDB origin proxy builds its own headers and sends CLIENT_HEADER only.
    """
    peer = _address(request.remote_addr or '')
    found = peer
    if peer is not None and peer.is_loopback:
        forwarded = request.headers.get('X-Forwarded-For')
        if forwarded is not None:
            found = _address(forwarded.rsplit(',', 1)[-1]) or peer
        else:
            found = _address(request.headers.get(CLIENT_HEADER, '')) or peer
    if found is None:
        return 'unknown'
    if found.version == 6:
        if found.ipv4_mapped:
            return str(found.ipv4_mapped)
        # One subscriber usually controls a whole /64.
        return str(ipaddress.ip_network((found, 64), strict=False))
    return str(found)


def cross_site():
    """True when browser metadata shows a request from another origin."""
    if request.headers.get('Sec-Fetch-Site', 'same-origin') != 'same-origin':
        return True
    origin = request.headers.get('Origin')
    return origin is not None and urlsplit(origin).netloc.lower() != request.host.lower()
