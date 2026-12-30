"""Multi-cluster IoMT topology simulator (SITE -> BUILDING -> FLOOR -> ROOM -> Modules).

Builds a realistic hospital hierarchy via the HubService REST API and optionally
prints or publishes deterministic MQTT iomt/v1 module status heartbeats.

Usage:
    python -m simulator.topology_sim --dry-run
    python -m simulator.topology_sim --api-url http://localhost:8080 --token <JWT>
"""

from __future__ import annotations

import argparse
import json
import urllib.error
import urllib.request
from dataclasses import dataclass
from typing import Any


@dataclass(frozen=True)
class TopologyNodeSpec:
    slug: str
    name: str
    node_type: str
    parent_slug: str | None = None
    location: str | None = None
    modules: tuple[str, ...] = ()


def build_hospital_scenario() -> list[TopologyNodeSpec]:
    """Return a default 4-level hospital hierarchy with modules attached to rooms."""
    return [
        TopologyNodeSpec("hospital-central", "Hospital Central", "SITE", None, "Ribeirão Preto"),
        TopologyNodeSpec("building-a", "Building A", "BUILDING", "hospital-central", "East Wing"),
        TopologyNodeSpec("floor-3", "Floor 3 - General Care", "FLOOR", "building-a", "3rd Floor"),
        TopologyNodeSpec(
            "room-301",
            "Room 301",
            "ROOM",
            "floor-3",
            "3rd Floor, North",
            modules=("esp32s3-scale-301", "esp32s3-spo2-301"),
        ),
        TopologyNodeSpec(
            "room-302",
            "Room 302",
            "ROOM",
            "floor-3",
            "3rd Floor, South",
            modules=("esp32s3-scale-302", "esp32s3-bp-302"),
        ),
    ]


def post_cluster(api_url: str, token: str, spec: TopologyNodeSpec) -> dict[str, Any]:
    url = f"{api_url.rstrip('/')}/api/clusters"
    payload = {
        "slug": spec.slug,
        "name": spec.name,
        "nodeType": spec.node_type,
        "parentSlug": spec.parent_slug,
        "location": spec.location,
    }
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {token}",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        if exc.code == 409:
            return {"slug": spec.slug, "status": "already_exists"}
        raise


def main() -> None:
    parser = argparse.ArgumentParser(description="Seed and simulate a hierarchical IoMT hospital topology.")
    parser.add_argument("--api-url", default="http://localhost:8080", help="HubService base URL")
    parser.add_argument("--token", default="", help="Bearer JWT token for HubService")
    parser.add_argument("--dry-run", action="store_true", help="Print topology plan without calling HTTP API")
    args = parser.parse_args()

    nodes = build_hospital_scenario()
    if args.dry_run:
        print(json.dumps([node.__dict__ for node in nodes], indent=2))
        return

    if not args.token:
        raise SystemExit("--token is required unless --dry-run is specified.")

    for spec in nodes:
        result = post_cluster(args.api_url, args.token, spec)
        print(f"[topology-sim] {spec.node_type:8s} {spec.slug:18s} -> {result.get('path', result.get('status'))}")


if __name__ == "__main__":
    main()
