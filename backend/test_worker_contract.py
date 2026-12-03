"""Kontrakt HTTP pilota FastAPI uruchomiony przeciw Workerowi Cloudflare (backend/worker).

Uruchom `npm run dev` w backend/worker, potem:
    CHATRA_WORKER_URL=http://127.0.0.1:8787 python -m pytest -q test_worker_contract.py
Bez zmiennej środowiskowej testy są pomijane. Zegar przechodzi nagłówkiem X-Test-Clock (tylko tryb testowy na localhost).
"""
import json
import os
import secrets
from concurrent.futures import ThreadPoolExecutor

import httpx
import pytest

from test_api import CHUNK, DAY, MIB, Device, sha, spec

URL = os.getenv("CHATRA_WORKER_URL")
pytestmark = pytest.mark.skipif(not URL, reason="CHATRA_WORKER_URL not set")


@pytest.fixture
def remote():
    clock = [1_800_000_000]

    def stamp(request):
        request.headers["X-Test-Clock"] = str(clock[0])

    with httpx.Client(base_url=URL, timeout=60, event_hooks={"request": [stamp]}) as client:
        assert client.post("/__test/reset").status_code == 200
        yield client, clock


def sql(client, query, *params):
    response = client.post("/__test/sql", json={"query": query, "params": list(params)})
    assert response.status_code == 200, response.text
    return response.json()


def count(client, table):
    return sql(client, f"SELECT count(*) AS n FROM {table}")[0]["n"]


def devices(remote, first="+12025550101", second="+12025550102"):
    client, clock = remote
    a, b = Device(client, clock, first), Device(client, clock, second)
    a.activate()
    b.activate()
    return a, b


def paired(remote):
    a, b = devices(remote)
    a.opt_in()
    b.opt_in()
    assert not a.discover(b)
    assert b.discover(a)
    return a, b


def delivered(a, b, contents=None, link=False):
    contents = contents or [b"image" * 70_000, b"video" * 53_000]
    files = [spec(data) for data in contents]
    if link:
        created = a.request("POST", "/v1/transfers", {"delivery": "link", "files": files}, headers={"Idempotency-Key": secrets.token_hex(16)})
    else:
        created = a.create(b, files)
    assert created.status_code == 201, created.text
    transfer = created.json()["transferId"]
    for position, data in enumerate(contents):
        ticket = a.ticket(transfer, position)
        for offset in range(0, len(data), CHUNK):
            assert a.put(ticket, data[offset:offset + CHUNK], offset).status_code == 200
    result = a.request("POST", f"/v1/transfers/{transfer}/finalize")
    assert result.status_code == 200, result.text
    return result.json(), contents


def test_wrong_code_replay_and_rate_limit(remote):
    client, clock = remote
    a = Device(client, clock, "+12025550103")
    challenge = a.start().json()["challengeId"]
    assert a.start().status_code == 429
    for _ in range(4):
        assert a.check(challenge, "123457").status_code == 401
    assert a.check(challenge).status_code == 200
    assert a.check(challenge).status_code == 401
    assert Device(client, clock, a.number).check(challenge).status_code == 401
    b = Device(client, clock, "+12025550104")
    challenge = b.start().json()["challengeId"]
    for _ in range(5):
        assert b.check(challenge, "123457").status_code == 401
    assert b.check(challenge).status_code == 401


def test_session_rotation_stolen_session_replay_and_recovery(remote):
    a, b = paired(remote)
    path = "/v1/transfers"
    nonce = secrets.token_hex(16)
    assert a.request("GET", path, nonce=nonce).status_code == 200
    assert a.request("GET", path, nonce=nonce).json()["code"] == "replayed_request"
    b.token = a.token
    assert b.request("GET", path).json()["code"] == "invalid_proof"
    previous = a.token
    assert a.rotate().status_code == 200
    current = a.token
    a.token = previous
    assert a.request("GET", path).json()["code"] == "session_expired"
    a.token = current
    transfer = a.create(b, [spec(b"data")]).json()["transferId"]
    a.clock[0] += 601
    replacement = Device(a.client, a.clock, a.number)
    replacement.activate()
    assert a.rotate().json()["code"] == "binding_required"
    assert replacement.request("GET", f"{path}/{transfer}").status_code == 404
    assert replacement.request("DELETE", "/v1/binding").status_code == 204
    assert replacement.rotate().status_code == 401


def test_discovery_consent_and_pair_budget(remote):
    a, b = devices(remote)
    a.opt_in()
    assert not a.discover(b)
    b.opt_in()
    assert not a.discover(b)
    assert b.discover(a)
    assert a.discover(b)
    assert b.request("PUT", "/v1/discovery", {"enabled": False}).status_code == 204
    assert not a.discover(b)
    for _ in range(8):
        assert not a.discover(b)
    response = a.request("POST", "/v1/capabilities/lookup", {"number": b.number})
    assert response.status_code == 429
    assert int(response.headers["Retry-After"]) > 0


def test_transfer_resume_idempotency_checksum_and_finalize_race(remote):
    client, clock = remote
    a, b = paired(remote)
    data = b"a" * CHUNK + b"tail"
    key = secrets.token_hex(16)
    first = a.create(b, [spec(data)], key)
    assert first.status_code == 201, first.text
    id_ = first.json()["transferId"]
    path = f"/v1/transfers/{id_}"
    ticket = a.ticket(id_)
    assert a.put(ticket, data[:CHUNK], 0, sha(b"wrong")).status_code == 422
    assert a.put(ticket, data[-4:], CHUNK).json()["code"] == "wrong_offset"
    assert a.put(ticket, data[:CHUNK], 0).json()["offset"] == CHUNK
    assert b.put(ticket, data[-4:], CHUNK).status_code == 403
    assert b.request("GET", path).status_code == 404
    assert a.request("POST", f"{path}/finalize").json()["code"] == "incomplete_transfer"
    clock[0] += 301
    assert a.put(ticket, data[-4:], CHUNK).status_code == 403
    assert a.create(b, [spec(b"different")], key).json()["code"] == "idempotency_conflict"
    assert a.create(b, [spec(data)], key).json()["files"][0]["offset"] == CHUNK
    ticket = a.ticket(id_)
    assert a.put(ticket, data[:CHUNK], 0).json()["offset"] == CHUNK
    assert a.put(ticket, data[-4:], CHUNK).json()["offset"] == len(data)
    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(lambda _: a.request("POST", f"{path}/finalize"), range(2)))
    assert all(response.status_code == 200 for response in results)
    assert results[0].json() == results[1].json()
    assert results[0].json()["state"] == "finalized" and results[0].json()["envelopeId"]
    assert count(client, "chunks") == 2
    assert count(client, "draft_envelopes") == 1


def test_final_digest_mismatch_releases_bytes(remote):
    client, _ = remote
    a, b = paired(remote)
    id_ = a.create(b, [spec(b"abc")]).json()["transferId"]
    assert a.put(a.ticket(id_), b"abd", 0).status_code == 200
    assert a.request("POST", f"/v1/transfers/{id_}/finalize").json()["code"] == "file_checksum"
    assert a.request("GET", f"/v1/transfers/{id_}").json()["state"] == "invalid"
    assert count(client, "chunks") == 0
    assert count(client, "draft_envelopes") == 0


def test_quota_pagination_cancel_before_create_and_cleanup(remote):
    client, clock = remote
    a, b = paired(remote)
    part = {"mime": "video/mp4", "variant": "original", "size": 25 * MIB, "sha256": sha(b"x")}
    assert a.create(b, [part] * 3).status_code == 413
    first = a.create(b, [part, part])
    second = a.create(b, [part, part])
    assert first.status_code == second.status_code == 201
    assert a.create(b, [part]).json()["code"] == "storage_quota"
    page = a.request("GET", "/v1/transfers?limit=1").json()
    page2 = a.request("GET", f"/v1/transfers?limit=1&cursor={page['nextCursor']}").json()
    assert page["items"][0]["transferId"] != page2["items"][0]["transferId"]
    assert page2["nextCursor"] is None
    cancel = secrets.token_hex(16)
    assert a.request("DELETE", f"/v1/transfer-requests/{cancel}").status_code == 204
    assert a.create(b, [part], cancel).json()["code"] == "transfer_expired"
    clock[0] += DAY + 1
    assert client.post("/__test/cleanup").status_code == 200
    assert a.rotate().status_code == 200
    assert not a.request("GET", "/v1/transfers").json()["items"]
    assert a.create(b, [part, part]).status_code == 201


def test_request_size_validation_and_error_redaction(remote):
    client, _ = remote
    assert client.post("/v1/number-challenges", content=b"x" * 8193).status_code == 413
    response = client.post("/v1/number-challenges", json={"number": "private text", "publicKey": "no"})
    assert response.status_code == 400 and "private text" not in response.text
    assert client.post("/v1/number-challenges", json={"number": "+12025550101", "publicKey": "x" * 161}).status_code == 413
    assert client.post("/v1/number-challenges", json={"number": "+12025550101", "publicKey": "x" * 120, "extra": 1}).status_code == 400
    assert client.get("/v1/unknown").json()["code"] == "not_found"


def test_play_verification_ack_pending_and_refund(remote):
    client, _ = remote
    item = {
        "productLineItem": [{"productId": "chatra_pro", "productOfferDetails": {
            "quantity": 1, "refundableQuantity": 1, "consumptionState": "CONSUMPTION_STATE_YET_TO_BE_CONSUMED"}}],
        "purchaseStateContext": {"purchaseState": "PURCHASED"},
        "acknowledgementState": "ACKNOWLEDGEMENT_STATE_PENDING",
    }

    def verify(product="chatra_pro"):
        return client.post("/v1/billing/google-play/verify", json={"productId": product, "token": "token-1"})

    client.post("/__test/play", json={"item": item})
    assert verify().json() == {"state": "active"}
    assert len(client.post("/__test/play-log").json()["acks"]) == 1
    assert verify("other").json() == {"state": "invalid"}
    pending = json.loads(json.dumps(item)); pending["purchaseStateContext"]["purchaseState"] = "PENDING"
    client.post("/__test/play", json={"item": pending})
    assert verify().json() == {"state": "pending"}
    refunded = json.loads(json.dumps(item)); refunded["productLineItem"][0]["productOfferDetails"]["refundableQuantity"] = 0
    client.post("/__test/play", json={"item": refunded})
    assert verify().json() == {"state": "invalid"}
    client.post("/__test/play", json={"item": item, "ackStatus": 409})
    assert verify().status_code == 503  # Potwierdzenie się nie udało: brak uprawnienia, ponów później.
    client.post("/__test/play", json={"item": item, "status": 500})
    assert verify().json()["code"] == "provider_unavailable"


def test_offline_sync_download_receipt_and_authorization(remote):
    client, clock = remote
    a, b = paired(remote)
    outsider = Device(client, clock, "+12025550103")
    outsider.activate()
    response, contents = delivered(a, b)
    envelope, transfer = response["envelopeId"], response["transferId"]
    path = f"/v1/envelopes/{envelope}"
    assert outsider.request("GET", path).status_code == 404
    assert outsider.request("GET", f"{path}/files/0/chunks?offset=0").status_code == 404
    assert a.request("GET", f"{path}/files/0/chunks?offset=0").status_code == 404
    with ThreadPoolExecutor(max_workers=2) as pool:
        repeats = list(pool.map(lambda _: a.request("POST", f"/v1/transfers/{transfer}/finalize").json(), range(2)))
    assert repeats == [response, response]
    inbox = b.request("GET", "/v1/inbox?limit=1").json()
    assert [i["kind"] for i in inbox["items"]] == ["envelope"]
    assert not inbox["hasMore"]
    assert b.request("GET", "/v1/inbox").json() == inbox
    assert b.request("GET", f"/v1/inbox?cursor={inbox['cursor']}").json()["items"] == []
    assert a.request("GET", f"/v1/inbox?cursor={inbox['cursor']}").status_code == 400
    metadata = b.request("GET", path).json()
    assert metadata["incoming"] and metadata["sender"] == a.number and metadata["recipient"] == b.number
    assert a.request("GET", path).json()["downloadedAt"] is None
    assert b.request("GET", f"{path}/files/0/chunks?offset={2 ** 100}").status_code == 400
    assert b.request("GET", f"{path}/files/{2 ** 100}/chunks?offset=0").status_code == 400
    assert b.request("GET", f"{path}/files/0/chunks?offset=1").status_code == 400
    for position, original in enumerate(contents):
        chunks = []
        for offset in range(0, len(original), CHUNK):
            part = b.request("GET", f"{path}/files/{position}/chunks?offset={offset}")
            assert part.status_code == 200 and part.headers["cache-control"] == "no-store"
            chunks.append(part.content)
        assert b"".join(chunks) == original
    assert b.request("POST", f"{path}/receipt", {"files": [sha(b"wrong")]}).status_code == 422
    hashes = {"files": [sha(data) for data in contents]}
    receipt = b.request("POST", f"{path}/receipt", hashes).json()
    clock[0] += 3
    assert b.request("POST", f"{path}/receipt", hashes).json() == receipt
    assert a.request("POST", f"{path}/receipt", hashes).status_code == 404
    assert a.request("GET", path).json()["downloadedAt"] == receipt["downloadedAt"]
    assert [i["kind"] for i in a.request("GET", "/v1/inbox").json()["items"]] == ["sent", "downloaded"]


def test_push_outbox_retries_are_only_signals(remote):
    client, clock = remote
    a, b = paired(remote)
    assert b.request("PUT", "/v1/push-registration", {"token": "push-token-for-b-0001"}).status_code == 204
    delivered(a, b, [b"bytes"])
    first = client.post("/__test/dispatch-push", json={"modes": ["unavailable"]}).json()["sends"]
    assert len(first) == 1 and first[0]["token"] == "push-token-for-b-0001" and len(first[0]["event"]) == 32
    assert client.post("/__test/dispatch-push", json={"modes": ["ok"]}).json()["sends"] == []  # Wstrzymane do push_after.
    clock[0] += 5
    retried = client.post("/__test/dispatch-push", json={"modes": ["ok"]}).json()["sends"]
    assert retried == first  # Ten sam niejawny identyfikator zdarzenia.
    assert client.post("/__test/dispatch-push", json={"modes": ["ok"]}).json()["sends"] == []
    assert b.request("PUT", "/v1/push-registration", {"token": "push-token-for-b-0002"}).status_code == 204
    b_cursor = b.request("GET", "/v1/inbox").json()
    assert [i["kind"] for i in b_cursor["items"]] == ["envelope"]
    a.request("DELETE", f"/v1/transfers/{sql(client, 'SELECT id FROM transfers')[0]['id']}")
    gone = client.post("/__test/dispatch-push", json={"modes": ["unregistered"]}).json()["sends"]
    assert len(gone) == 1
    assert count(client, "push_tokens") == 0


def test_link_consent_idempotency_revoke_public_headers_and_expiry(remote):
    client, clock = remote
    a, b = paired(remote)
    result, contents = delivered(a, b, link=True)
    assert b.request("GET", "/v1/inbox").json()["items"] == []
    path = f"/v1/transfers/{result['transferId']}/shares"
    headers = {"Idempotency-Key": secrets.token_hex(16)}
    assert a.request("POST", path, {"consent": False}, headers=headers).status_code == 400
    shared = a.request("POST", path, {"consent": True, "ttlSeconds": 60}, headers=headers)
    assert shared.status_code == 201, shared.text
    shared = shared.json()
    assert a.request("POST", path, {"consent": True}, headers=headers).json() == shared
    token = shared["path"].split("#")[1]
    metadata = client.post("/v1/public-shares/resolve", json={"token": token})
    assert metadata.status_code == 200 and "sender" not in metadata.json()
    for position, original in enumerate(contents):
        actual = b"".join(client.post("/v1/public-shares/chunk", json={"token": token, "position": position, "offset": offset}).content
                          for offset in range(0, len(original), CHUNK))
        assert actual == original
    page = client.get("/r/")
    assert page.status_code == 200 and "<html" in page.text.lower()
    assert "noindex" in page.headers["x-robots-tag"] and page.headers["referrer-policy"] == "no-referrer"
    assert "default-src 'none'" in page.headers["content-security-policy"]
    assert client.get("/r/app.js").status_code == 200
    assert b.request("DELETE", f"/v1/shares/{shared['id']}").status_code == 404
    assert a.request("DELETE", f"/v1/shares/{shared['id']}").status_code == 204
    assert client.post("/v1/public-shares/resolve", json={"token": token}).status_code == 410
    assert a.request("POST", path, {"consent": True}, headers=headers).status_code == 410
    next_key = {"Idempotency-Key": secrets.token_hex(16)}
    second = a.request("POST", path, {"consent": True, "ttlSeconds": 60}, headers=next_key).json()
    clock[0] += 61
    client.post("/__test/cleanup")
    assert client.post("/v1/public-shares/resolve", json={"token": second["path"].split("#")[1]}).status_code == 410
    assert a.request("POST", path, {"consent": True}, headers=next_key).status_code == 410
    assert token not in json.dumps(sql(client, "SELECT * FROM shares"))


def test_revocation_cursor_compaction_and_restore_barrier(remote):
    client, clock = remote
    a, b = paired(remote)
    response, _ = delivered(a, b, [b"bytes"])
    envelope = response["envelopeId"]
    cursor = b.request("GET", "/v1/inbox").json()["cursor"]
    assert a.request("DELETE", f"/v1/transfers/{response['transferId']}").status_code == 204
    assert b.request("GET", f"/v1/envelopes/{envelope}/files/0/chunks?offset=0").status_code == 404
    assert [e["kind"] for e in b.request("GET", f"/v1/inbox?cursor={cursor}").json()["items"]] == ["revoked"]
    clock[0] += 31 * DAY
    a.activate()
    b.activate()
    client.post("/__test/cleanup")
    assert b.request("GET", f"/v1/inbox?cursor={cursor}").status_code == 409
    assert b.request("GET", "/v1/inbox").status_code == 200
    # Bariera po odtworzeniu kopii: każda instalacja musi się aktywować od nowa.
    assert client.post("/__test/restore-barrier").status_code == 200
    assert b.request("GET", "/v1/inbox").status_code == 401
    assert count(client, "installations") == 0


def test_exact_ttl_health_and_encrypted_routing_address(remote):
    client, clock = remote
    a, b = paired(remote)
    response, _ = delivered(a, b, [b"bytes"], link=True)
    shared = a.request("POST", f"/v1/transfers/{response['transferId']}/shares", {"consent": True, "ttlSeconds": 60},
                       headers={"Idempotency-Key": secrets.token_hex(16)}).json()
    token = shared["path"].split("#")[1]
    clock[0] += 59
    assert client.post("/v1/public-shares/resolve", json={"token": token}).status_code == 200
    clock[0] += 1
    assert client.post("/v1/public-shares/resolve", json={"token": token}).status_code == 410
    assert client.post("/v1/public-shares/resolve", json={"token": token + "wrong"}).status_code == 410
    row = sql(client, "SELECT phone_cipher, phone FROM installations WHERE id=?", a.installation)[0]
    assert a.number.encode().hex() not in row["phone_cipher"]["hex"] and a.number not in row["phone"]
    assert client.post("/__test/routing-number", json={"installation": a.installation}).json()["number"] == a.number
    assert not client.post("/__test/health").json()["alert"]
    clock[0] += 8 * DAY
    assert client.post("/__test/health").json()["alert"]  # Sprzątanie spóźnione.
    client.post("/__test/cleanup")
    assert not client.post("/__test/health").json()["alert"]
    assert client.post("/v1/public-shares/chunk", json={"token": token, "position": 0, "offset": 0}).status_code == 410


def test_four_original_images_38_2mb_upload_download_and_receipt(remote):
    a, b = paired(remote)
    contents = [os.urandom(9_550_000) for _ in range(4)]
    response, _ = delivered(a, b, contents)
    path = f"/v1/envelopes/{response['envelopeId']}"
    for position, original in enumerate(contents):
        data = b"".join(b.request("GET", f"{path}/files/{position}/chunks?offset={offset}").content for offset in range(0, len(original), CHUNK))
        assert sha(data) == sha(original)
    assert b.request("POST", f"{path}/receipt", {"files": [sha(data) for data in contents]}).status_code == 200
