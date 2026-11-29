"""What the four fakes in tools/conn share: the server's arguments, a quiet handler and the serve loop.

Each fake imports it after sys.path.insert(0, HERE), since the desk tests run them with python3 -I.
"""
import ssl
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


def add_server_args(p, default_port):
    """--host, --port, --cert, --key and --quiet, the same in every fake but the default port."""
    p.add_argument('--host', default='127.0.0.1')
    p.add_argument('--port', type=int, default=default_port, help='0 picks a free port, printed as "port <n>"')
    p.add_argument('--cert', help='PEM certificate chain: serve https')
    p.add_argument('--key', help='PEM private key for --cert')
    p.add_argument('--quiet', action='store_true', help='print no request lines')


class QuietHandler(BaseHTTPRequestHandler):
    """A handler that logs nothing of its own (each fake prints its own request lines)."""
    sys_version = ''

    def log_message(self, fmt, *args):
        pass


def serve(handler, a):
    """Serve [handler] on a.host:a.port (https, TLS 1.2 or later, with --cert), print "port <n>", run until stopped."""
    httpd = ThreadingHTTPServer((a.host, a.port), handler)
    httpd.daemon_threads = True
    if a.cert:
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.minimum_version = ssl.TLSVersion.TLSv1_2
        ctx.load_cert_chain(a.cert, a.key)
        httpd.socket = ctx.wrap_socket(httpd.socket, server_side=True)
    print(f'port {httpd.server_address[1]}', flush=True)
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        httpd.server_close()
