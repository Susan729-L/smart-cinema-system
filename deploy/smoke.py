"""Verify the running Compose stack through its local Nginx entry point."""

import argparse
import getpass
import json
from http.cookiejar import CookieJar
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode, urljoin, urlsplit
from urllib.request import HTTPCookieProcessor, HTTPRedirectHandler, Request, build_opener


class SmokeError(Exception):
    pass


class NoRedirects(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def request_json(opener, base_url, path, *, body=None, content_type=None, token=None):
    headers = {"Accept": "application/json"}
    if content_type:
        headers["Content-Type"] = content_type
    if token:
        headers["Authorization"] = f"Bearer {token}"
    with opener.open(Request(base_url + path, data=body, headers=headers), timeout=10) as response:
        return json.load(response)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default="http://127.0.0.1:8080")
    parser.add_argument("--username", default="checker01")
    args = parser.parse_args()
    base_url = args.base_url.rstrip("/")
    password = getpass.getpass("Shared checker password: ")
    credentials = {"username": args.username, "password": password}
    cookies = CookieJar()
    opener = build_opener(HTTPCookieProcessor(cookies))
    try:
        login = request_json(
            opener, base_url, "/api/auth/login",
            body=json.dumps(credentials).encode("utf-8"), content_type="application/json",
        )
        token = login.get("accessToken") if isinstance(login, dict) else None
        if not isinstance(token, str) or not token:
            raise SmokeError("Auth login did not return an access token.")
        identity = request_json(opener, base_url, "/api/auth/me", token=token)
        if not isinstance(identity, dict) or identity.get("username") != args.username:
            raise SmokeError("Auth identity did not match the shared account.")
        print("PASS  Auth login and JWT identity")

        for path in ("/api/movies", "/api/showtimes"):
            results = request_json(opener, base_url, path)
            if not isinstance(results, list):
                raise SmokeError(f"Expected a list from {path}.")
            print(f"PASS  {path} (HTTP 200, {len(results)} records)")

        checkin_search = "/ticket-admin/api/search"
        try:
            with build_opener(NoRedirects()).open(base_url + checkin_search, timeout=10):
                raise SmokeError("An anonymous check-in request did not redirect.")
        except HTTPError as response:
            with response:
                origin = urlsplit(base_url)
                redirect = urlsplit(urljoin(base_url + "/", response.headers.get("Location", "")))
                if (
                    response.code != 302
                    or (redirect.scheme, redirect.netloc) != (origin.scheme, origin.netloc)
                    or redirect.path.split(";", 1)[0] != "/ticket-admin/api/login"
                ):
                    raise SmokeError("Expected an anonymous 302 to the check-in login on the same origin.")
        print("PASS  Anonymous check-in request redirects to the same origin")

        checkin_login = request_json(
            opener, base_url, "/ticket-admin/api/login",
            body=urlencode(credentials).encode("ascii"),
            content_type="application/x-www-form-urlencoded",
        )
        if (
            not isinstance(checkin_login, dict)
            or checkin_login.get("authenticated") is not True
            or checkin_login.get("username") != args.username
            or "CHECKER" not in (checkin_login.get("roles") or [])
        ):
            raise SmokeError("Check-in login did not authenticate the shared CHECKER account.")
        if not any(cookie.name == "JSESSIONID" and cookie.path == "/" for cookie in cookies):
            raise SmokeError("Check-in login returned no JSESSIONID with Path=/.")
        search_results = request_json(opener, base_url, checkin_search)
        if not isinstance(search_results, dict) or not isinstance(search_results.get("hits"), list):
            raise SmokeError("The check-in session could not access the protected search endpoint.")
        print("PASS  Check-in login and access with the Shiro session cookie")
    except HTTPError as error:
        parser.exit(1, f"FAIL  HTTP {error.code} on {error.filename}\n")
    except (URLError, ValueError, SmokeError) as error:
        parser.exit(1, f"FAIL  {error}\n")


if __name__ == "__main__":
    main()
