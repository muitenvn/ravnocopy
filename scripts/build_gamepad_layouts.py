#!/usr/bin/env python3
"""
Ravno Smart Gamepad Layout Catalog Builder (for muitenvn/sever-ravno).

Builds and updates `docs/gamepad-layouts.json` consumed by Ravno's
`SmartGamepadLayoutCatalog.kt` from three layered sources:
  1. Community layouts from Better xCloud (MIT license, redphx/better-xcloud)
     converted safely from Microsoft Touch Adaptation Kit (TAK v4.0) JSON.
  2. AI optimization for popular Xbox Cloud Gaming titles via Gemini API
     (`GEMINI_API_KEY`) with automatic fallback to GitHub Models (`GITHUB_TOKEN`).
  3. Deterministic genre heuristics using official Microsoft Game Pass SIGL
     genre catalogs and game metadata.

Every output profile passes strict safety validation before being written:
  - Scales clamped to [0.75, 1.40]
  - Essential buttons (`btn_menu`, `btn_view`, `btn_xbox`, `left_stick`, `abxy`)
    are NEVER hidden
  - Only valid Ravno node IDs and Xbox gamepad button indices (0..16) are kept
  - Existing valid entries are preserved if upstream APIs are temporarily unreachable
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from typing import Any

USER_AGENT = "Ravno-GamepadCatalog-Bot/1.0 (+https://github.com/muitenvn/sever-ravno)"

# Official Microsoft Game Pass / Xbox Cloud Gaming SIGL endpoints
SIGL_ENDPOINTS = {
    "popular": "https://catalog.gamepass.com/sigls/v2?id=6a589fa0-d493-472b-8e20-3813699d7056&language=en-us&market=US",
    "free_to_play": "https://catalog.gamepass.com/sigls/v2?id=51f14e5d-bdcb-4e04-b9cb-76e5057702df&language=en-us&market=US",
    "recently_added": "https://catalog.gamepass.com/sigls/v2?id=06323672-b8c8-43cc-b0de-32d5a9834749&language=en-us&market=US",
    "cloud_all": "https://catalog.gamepass.com/sigls/v2?id=29a81209-df6f-41fd-a528-2ae6b91f719c&language=en-us&market=US",
}

GENRE_SIGL_ENDPOINTS = {
    "SHOOTER": "https://catalog.gamepass.com/sigls/v2?id=725d2704-860d-4bdf-a827-ac93dc729a96&language=en-us&market=US",
    "FIGHTING": "https://catalog.gamepass.com/sigls/v2?id=d34a6cdb-e678-4193-89a1-0dc86360cfa7&language=en-us&market=US",
    "STRATEGY": "https://catalog.gamepass.com/sigls/v2?id=67aaebe2-6215-4258-aeab-2c837bc7e34c&language=en-us&market=US",
    "SIMULATION": "https://catalog.gamepass.com/sigls/v2?id=cd6e5cbb-9f14-4d0d-bb38-a4b22b10f403&language=en-us&market=US",
    "RPG": "https://catalog.gamepass.com/sigls/v2?id=455e5b52-9454-41ad-a00a-9f2d5e9d6549&language=en-us&market=US",
}

DISPLAY_CATALOG_URL = (
    "https://displaycatalog.mp.microsoft.com/v7.0/products"
    "?bigIds={ids}&market=US&languages=en-us&fieldsTemplate=browse&MS-CV=DGU1mcuYo0WMMp+F.1"
)

BETTER_XCLOUD_TREE_URLS = [
    ("gh-pages", "https://api.github.com/repos/redphx/better-xcloud/git/trees/gh-pages?recursive=1"),
    ("main", "https://api.github.com/repos/redphx/better-xcloud/git/trees/main?recursive=1"),
]

BETTER_XCLOUD_RAW_TEMPLATE = "https://raw.githubusercontent.com/redphx/better-xcloud/{branch}/{path}"

GEMINI_MODELS = [
    "gemini-2.5-flash",
    "gemini-2.0-flash",
]
GEMINI_ENDPOINT_TEMPLATE = "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
GITHUB_MODELS_ENDPOINT = "https://models.github.ai/inference/chat/completions"
GITHUB_MODELS_NAME = "openai/gpt-4o-mini"

ALLOWED_NODE_IDS = {
    "btn_lt", "btn_lb", "btn_l3", "btn_r3", "btn_rb", "btn_rt",
    "btn_view", "btn_xbox", "btn_menu",
    "left_stick", "right_stick", "dpad",
    "dpad_up", "dpad_down", "dpad_left", "dpad_right",
    "abxy", "btn_a", "btn_b", "btn_x", "btn_y",
}

PROTECTED_ESSENTIAL_NODES = {
    "btn_menu", "btn_view", "btn_xbox", "left_stick", "abxy",
}

TOGGLE_ELIGIBLE_NODES = {
    "btn_lt", "btn_lb", "btn_l3", "btn_r3", "btn_rb", "btn_rt",
    "btn_a", "btn_b", "btn_x", "btn_y",
}

VALID_PRESETS = {"STANDARD", "FPS_PRO", "RACING", "FIGHTING", "SPORTS", "COMPACT"}
VALID_GENRES = {"FPS", "RACING", "FIGHTING", "SPORTS", "RPG_STRATEGY", "STANDARD"}
VALID_SOURCES = {"community_better_xcloud", "ai_github", "genre_auto"}

# Standard W3C Gamepad / Xbox button index map (0..16)
TAK_ACTION_TO_XBOX_INDEX = {
    "gamepada": 0,
    "gamepadb": 1,
    "gamepadx": 2,
    "gamepady": 3,
    "leftbumper": 4,
    "rightbumper": 5,
    "lefttrigger": 6,
    "righttrigger": 7,
    "view": 8,
    "menu": 9,
    "leftthumb": 10,
    "rightthumb": 11,
    "dpadup": 12,
    "dpaddown": 13,
    "dpadleft": 14,
    "dpadright": 15,
    "nexus": 16,
}

TAK_ACTION_TO_NODE_ID = {
    "gamepada": "btn_a",
    "gamepadb": "btn_b",
    "gamepadx": "btn_x",
    "gamepady": "btn_y",
    "leftbumper": "btn_lb",
    "rightbumper": "btn_rb",
    "lefttrigger": "btn_lt",
    "righttrigger": "btn_rt",
    "leftthumb": "btn_l3",
    "rightthumb": "btn_r3",
    "view": "btn_view",
    "menu": "btn_menu",
    "dpadup": "dpad_up",
    "dpaddown": "dpad_down",
    "dpadleft": "dpad_left",
    "dpadright": "dpad_right",
}

RACING_KEYWORDS = (
    "forza", "need for speed", "nfs", "dirt", "f1 ", "f1-", "f1_", "grid",
    "wreckfest", "burnout", "asphalt", "hot wheels", "motogp", "snowrunner",
    "mudrunner", "the crew", "rally", "drift", "racing", "motorsport", "nascar",
    "assetto", "carx",
)
FIGHTING_KEYWORDS = (
    "mortal kombat", "street fighter", "tekken", "injustice", "killer instinct",
    "guilty gear", "fighterz", "soulcalibur", "king of fighters", "brawlhalla",
    "fighting", "ufc", "wwe", "boxing",
)
SPORTS_KEYWORDS = (
    "fifa", "ea sports fc", "fc 24", "fc 25", "fc 26", "nba 2k", "madden",
    "nhl ", "mlb ", "pga tour", "rocket league", "efootball", "football",
    "soccer", "tennis", "golf", "descenders", "riders republic", "skate", "steep",
)
FPS_KEYWORDS = (
    "fortnite", "halo", "call of duty", "warzone", "black ops", "modern warfare",
    "battlefield", "doom", "apex", "overwatch", "rainbow six", "sniper",
    "far cry", "gears", "destiny", "titanfall", "wolfenstein", "borderlands",
    "pubg", "crysis", "metro", "stalker", "payday", "insurgency", "hell let loose",
    "quake", "atomic heart", "deathloop", "prey", "dishonored", "high on life",
    "robocop", "the finals", "shooter",
)
RPG_STRATEGY_KEYWORDS = (
    "starfield", "skyrim", "oblivion", "persona", "diablo", "octopath",
    "age of empires", "civilization", "cities: skylines", "stellaris",
    "football manager", "baldur", "sea of stars", "final fantasy", "metaphor",
    "expedition 33", "slay the spire", "vampire survivors", "balatro", "stardew",
    "dragon age", "mass effect", "witcher", "fallout", "pillars of eternity",
    "wasteland", "xcom", "frostpunk", "crusader kings", "manor lords",
    "chained echoes", "pentiment", "citizen sleeper", "monster train",
)


def normalize_key(raw: str | None) -> str:
    if not raw:
        return ""
    text = raw.strip().lower()
    if text in {"generic", "xbox cloud game", "xbox game"}:
        return ""
    cleaned = re.sub(r"[^a-z0-9_-]", "_", text)
    cleaned = re.sub(r"_+", "_", cleaned).strip("_")
    return cleaned[:64]


def slugify_hyphen(raw: str | None) -> str:
    if not raw:
        return ""
    cleaned = re.sub(r"[^a-z0-9]+", "-", raw.strip().lower()).strip("-")
    return cleaned[:64]


def preset_for_genre(genre: str) -> str:
    return {
        "FPS": "FPS_PRO",
        "RACING": "RACING",
        "FIGHTING": "FIGHTING",
        "SPORTS": "SPORTS",
        "RPG_STRATEGY": "COMPACT",
        "STANDARD": "STANDARD",
    }.get(genre, "STANDARD")


def default_scales_for_genre(genre: str) -> dict[str, float]:
    if genre == "FPS":
        return {"btn_lt": 1.15, "btn_rt": 1.18, "btn_l3": 1.10, "btn_r3": 1.10}
    if genre == "RACING":
        return {"btn_lt": 1.22, "btn_rt": 1.25, "left_stick": 1.14, "right_stick": 0.85, "dpad": 0.90}
    if genre == "FIGHTING":
        return {"dpad": 1.22, "abxy": 1.18, "right_stick": 0.82, "btn_l3": 0.86, "btn_r3": 0.86}
    if genre == "SPORTS":
        return {"left_stick": 1.14, "abxy": 1.12, "btn_rt": 1.14, "right_stick": 0.88}
    if genre == "RPG_STRATEGY":
        return {"btn_l3": 0.90, "btn_r3": 0.90}
    return {}


def detect_genre(title: str, categories: list[str] | None = None, sigl_genres: set[str] | None = None) -> str:
    combined = f"{title} {' '.join(categories or [])}".lower()
    if any(kw in combined for kw in RACING_KEYWORDS):
        return "RACING"
    if any(kw in combined for kw in FIGHTING_KEYWORDS):
        return "FIGHTING"
    if any(kw in combined for kw in SPORTS_KEYWORDS):
        return "SPORTS"
    if any(kw in combined for kw in FPS_KEYWORDS):
        return "FPS"
    if any(kw in combined for kw in RPG_STRATEGY_KEYWORDS):
        return "RPG_STRATEGY"

    sg = sigl_genres or set()
    if "FIGHTING" in sg:
        return "FIGHTING"
    if "SHOOTER" in sg:
        return "FPS"
    if "STRATEGY" in sg or "RPG" in sg or "SIMULATION" in sg:
        return "RPG_STRATEGY"
    return "STANDARD"


def sanitize_profile(raw: dict[str, Any]) -> dict[str, Any] | None:
    """Strictly validates and clamps a profile to Ravno's safe runtime limits."""
    title = str(raw.get("title") or "").strip()[:80]
    product_id = str(raw.get("productId") or "").strip().upper()[:24]

    raw_keys = raw.get("keys") if isinstance(raw.get("keys"), list) else []
    keys_set: list[str] = []
    seen_keys: set[str] = set()
    candidates = list(raw_keys)
    if product_id:
        candidates.append(product_id.lower())
    if title:
        candidates.append(normalize_key(title))
        candidates.append(slugify_hyphen(title))
    for k in candidates:
        k_str = str(k or "").strip().lower()
        k_norm = normalize_key(k_str)
        for item in (k_str, k_norm):
            if item and len(item) >= 2 and item not in seen_keys:
                seen_keys.add(item)
                keys_set.append(item)

    if not keys_set:
        return None

    source = str(raw.get("source") or "genre_auto").strip().lower()
    if source not in VALID_SOURCES:
        source = "genre_auto"

    genre = str(raw.get("genre") or "STANDARD").strip().upper()
    if genre == "SHOOTER":
        genre = "FPS"
    elif genre in {"DRIVING"}:
        genre = "RACING"
    elif genre in {"RPG", "STRATEGY", "SIMULATION", "COMPACT"}:
        genre = "RPG_STRATEGY"
    if genre not in VALID_GENRES:
        genre = "STANDARD"

    base_preset = str(raw.get("basePreset") or "").strip().upper()
    if base_preset not in VALID_PRESETS:
        base_preset = preset_for_genre(genre)

    scales: dict[str, float] = {}
    raw_scales = raw.get("scales")
    if isinstance(raw_scales, dict):
        for node_id, val in raw_scales.items():
            if node_id not in ALLOWED_NODE_IDS:
                continue
            try:
                num = float(val)
            except (TypeError, ValueError):
                continue
            if num != num or num in (float("inf"), float("-inf")):
                continue
            clamped = round(max(0.75, min(1.40, num)), 2)
            if abs(clamped - 1.0) >= 0.03:
                scales[node_id] = clamped

    hidden_buttons: list[str] = []
    raw_hidden = raw.get("hiddenButtons")
    if isinstance(raw_hidden, list):
        for item in raw_hidden:
            node_id = str(item or "").strip()
            if (
                node_id in ALLOWED_NODE_IDS
                and node_id not in PROTECTED_ESSENTIAL_NODES
                and node_id not in hidden_buttons
                and len(hidden_buttons) < 4
            ):
                hidden_buttons.append(node_id)

    toggle_buttons: list[str] = []
    raw_toggles = raw.get("toggleButtons")
    if isinstance(raw_toggles, list):
        for item in raw_toggles:
            node_id = str(item or "").strip()
            if (
                node_id in TOGGLE_ELIGIBLE_NODES
                and node_id not in toggle_buttons
                and len(toggle_buttons) < 3
            ):
                toggle_buttons.append(node_id)

    custom_buttons: list[dict[str, Any]] = []
    raw_custom = raw.get("customButtons")
    if isinstance(raw_custom, list):
        seen_combos: set[tuple[int, ...]] = set()
        for entry in raw_custom:
            if not isinstance(entry, dict) or len(custom_buttons) >= 3:
                continue
            raw_btns = entry.get("buttons")
            if not isinstance(raw_btns, list):
                continue
            clean_btns = sorted({
                int(b) for b in raw_btns
                if isinstance(b, (int, float)) and not isinstance(b, bool) and 0 <= int(b) <= 16
            })
            if not clean_btns or len(clean_btns) > 3:
                continue
            combo_key = tuple(clean_btns)
            if combo_key in seen_combos:
                continue
            seen_combos.add(combo_key)
            custom_buttons.append({
                "isRound": bool(entry.get("isRound", True)),
                "buttons": clean_btns,
            })

    author = str(raw.get("author") or "").strip()[:48]
    analog_swipe = raw.get("analogSwipeTriggers")
    if not isinstance(analog_swipe, bool):
        analog_swipe = True if base_preset == "RACING" else None

    result: dict[str, Any] = {
        "title": title,
        "keys": keys_set[:6],
        "source": source,
        "genre": genre,
        "basePreset": base_preset,
    }
    if product_id:
        result["productId"] = product_id
    if author:
        result["author"] = author
    if scales:
        result["scales"] = scales
    if hidden_buttons:
        result["hiddenButtons"] = hidden_buttons
    if toggle_buttons:
        result["toggleButtons"] = toggle_buttons
    if analog_swipe is not None:
        result["analogSwipeTriggers"] = analog_swipe
    if bool(raw.get("abxySplit", False)):
        result["abxySplit"] = True
    if bool(raw.get("dpadSplit", False)):
        result["dpadSplit"] = True
    if custom_buttons:
        result["customButtons"] = custom_buttons
    return result


def http_get_json(url: str, headers: dict[str, str] | None = None, timeout: int = 12) -> Any:
    req_headers = {"User-Agent": USER_AGENT, "Accept": "application/json"}
    if headers:
        req_headers.update(headers)
    req = urllib.request.Request(url, headers=req_headers, method="GET")
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        data = resp.read().decode("utf-8", errors="replace")
        return json.loads(data)


def http_post_json(url: str, payload: dict[str, Any], headers: dict[str, str] | None = None, timeout: int = 35) -> Any:
    req_headers = {
        "User-Agent": USER_AGENT,
        "Accept": "application/json",
        "Content-Type": "application/json",
    }
    if headers:
        req_headers.update(headers)
    body = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=body, headers=req_headers, method="POST")
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        data = resp.read().decode("utf-8", errors="replace")
        return json.loads(data)


def fetch_sigl_ids(url: str) -> list[str]:
    try:
        arr = http_get_json(url, timeout=12)
    except Exception:
        return []
    if not isinstance(arr, list):
        return []
    out: list[str] = []
    for item in arr:
        if isinstance(item, dict) and item.get("id"):
            pid = str(item["id"]).strip().upper()
            if re.fullmatch(r"[A-Z0-9]{10,14}", pid):
                out.append(pid)
    return out


def fetch_xbox_catalog(max_games: int = 240) -> list[dict[str, Any]]:
    """Fetches popular, free-to-play, recently added, and genre-tagged Xbox Cloud games."""
    ordered_ids: list[str] = []
    seen: set[str] = set()
    priority_tags: dict[str, int] = {}

    for weight, sigl_name in ((3, "popular"), (2, "free_to_play"), (2, "recently_added"), (1, "cloud_all")):
        ids = fetch_sigl_ids(SIGL_ENDPOINTS[sigl_name])
        for pid in ids:
            priority_tags[pid] = max(priority_tags.get(pid, 0), weight)
            if pid not in seen and len(ordered_ids) < max_games:
                seen.add(pid)
                ordered_ids.append(pid)

    genre_map: dict[str, set[str]] = {}
    for g_name, g_url in GENRE_SIGL_ENDPOINTS.items():
        for pid in fetch_sigl_ids(g_url):
            genre_map.setdefault(pid, set()).add(g_name)

    games: list[dict[str, Any]] = []
    batch_size = 20
    for i in range(0, len(ordered_ids), batch_size):
        batch = ordered_ids[i : i + batch_size]
        url = DISPLAY_CATALOG_URL.format(ids=",".join(batch))
        try:
            payload = http_get_json(url, timeout=15)
        except Exception:
            continue
        products = payload.get("Products") if isinstance(payload, dict) else None
        if not isinstance(products, list):
            continue
        for prod in products:
            if not isinstance(prod, dict):
                continue
            pid = str(prod.get("ProductId") or "").strip().upper()
            loc_list = prod.get("LocalizedProperties") or []
            loc = loc_list[0] if loc_list and isinstance(loc_list[0], dict) else {}
            title = str(loc.get("ProductTitle") or "").strip()
            short_desc = str(loc.get("ShortDescription") or loc.get("ProductDescription") or "").strip()[:220]
            props = prod.get("Properties") if isinstance(prod.get("Properties"), dict) else {}
            cats = props.get("Categories") if isinstance(props.get("Categories"), list) else []
            cat_list = [str(c).strip() for c in cats if c]
            if not pid or not title:
                continue
            games.append({
                "productId": pid,
                "title": title,
                "categories": cat_list,
                "shortDescription": short_desc,
                "siglGenres": sorted(genre_map.get(pid, set())),
                "priority": priority_tags.get(pid, 1),
            })

    games.sort(key=lambda g: (-g["priority"], g["title"].lower()))
    return games


def _walk_tak_controls(node: Any, out: list[dict[str, Any]]) -> None:
    if isinstance(node, dict):
        if "type" in node:
            out.append(node)
        for v in node.values():
            _walk_tak_controls(v, out)
    elif isinstance(node, list):
        for item in node:
            _walk_tak_controls(item, out)


def parse_better_xcloud_tak_layout(
    tak_json: dict[str, Any],
    filename_stem: str,
    catalog_by_norm: dict[str, dict[str, Any]],
) -> dict[str, Any] | None:
    """Converts a Better xCloud TAK v4.0 JSON layout into a validated Ravno profile."""
    if not isinstance(tak_json, dict):
        return None
    content = tak_json.get("content")
    if not isinstance(content, dict):
        return None

    controls: list[dict[str, Any]] = []
    _walk_tak_controls(content, controls)
    if not controls:
        return None

    present_actions: set[str] = set()
    has_right_stick = False
    has_dpad = False
    toggle_nodes: list[str] = []
    combo_buttons: list[dict[str, Any]] = []
    has_analog_pull = False

    for ctrl in controls:
        ctype = str(ctrl.get("type") or "").strip().lower()
        if ctype == "joystick":
            axis = ctrl.get("axis") if isinstance(ctrl.get("axis"), dict) else {}
            output = str(axis.get("output") or "").strip().lower()
            if "right" in output:
                has_right_stick = True
        elif ctype in {"directionalpad", "dpad"}:
            has_dpad = True
        elif ctype in {"touchpad", "throttle"}:
            if ctype == "throttle":
                has_analog_pull = True

        action = ctrl.get("action")
        is_toggle = bool(ctrl.get("toggle", False))
        if isinstance(action, str):
            act_l = action.strip().lower()
            present_actions.add(act_l)
            if act_l.startswith("dpad"):
                has_dpad = True
            if is_toggle and act_l in TAK_ACTION_TO_NODE_ID:
                node_id = TAK_ACTION_TO_NODE_ID[act_l]
                if node_id in TOGGLE_ELIGIBLE_NODES and node_id not in toggle_nodes:
                    toggle_nodes.append(node_id)
        elif isinstance(action, list):
            combo_indices: list[int] = []
            for sub in action:
                sub_l = str(sub or "").strip().lower()
                present_actions.add(sub_l)
                if sub_l in TAK_ACTION_TO_XBOX_INDEX:
                    combo_indices.append(TAK_ACTION_TO_XBOX_INDEX[sub_l])
            uniq = sorted(set(combo_indices))
            if 2 <= len(uniq) <= 3:
                combo_buttons.append({"isRound": True, "buttons": uniq})

        # Check pull / analog hints on buttons (common in racing TAK layouts)
        if ctrl.get("pull") or ctrl.get("analog"):
            has_analog_pull = True

    raw_name = str(tak_json.get("name") or "").strip()
    clean_stem = re.sub(r"[-_]+", " ", filename_stem).strip()
    # Strip trailing variant tags like "(default)" or "-v2" when matching title
    title_guess = raw_name if raw_name and len(raw_name) >= 3 else clean_stem.title()
    author = str(tak_json.get("author") or "Better xCloud").strip()[:48]

    matched_cat = (
        catalog_by_norm.get(normalize_key(filename_stem))
        or catalog_by_norm.get(normalize_key(title_guess))
    )
    if matched_cat:
        title = matched_cat["title"]
        product_id = matched_cat["productId"]
        genre = detect_genre(title, matched_cat.get("categories"), set(matched_cat.get("siglGenres", [])))
    else:
        title = title_guess
        product_id = ""
        genre = detect_genre(title)

    base_preset = preset_for_genre(genre)
    scales = dict(default_scales_for_genre(genre))

    # Only hide optional controls when a community TAK layout clearly omits them
    hidden: list[str] = []
    if len(controls) >= 5:
        if not has_right_stick and "rightthumb" not in present_actions and genre in {"RACING", "FIGHTING", "RPG_STRATEGY"}:
            hidden.append("right_stick")
        if "leftthumb" not in present_actions and len(hidden) < 3:
            hidden.append("btn_l3")
        if "rightthumb" not in present_actions and len(hidden) < 3:
            hidden.append("btn_r3")
        if not has_dpad and genre == "RACING" and len(hidden) < 3:
            hidden.append("dpad")

    keys = [normalize_key(filename_stem), slugify_hyphen(filename_stem)]
    if title:
        keys.append(normalize_key(title))
    if product_id:
        keys.append(product_id.lower())

    return sanitize_profile({
        "productId": product_id,
        "title": title,
        "keys": keys,
        "source": "community_better_xcloud",
        "author": author,
        "genre": genre,
        "basePreset": base_preset,
        "scales": scales,
        "hiddenButtons": hidden,
        "toggleButtons": toggle_nodes[:3],
        "analogSwipeTriggers": True if (has_analog_pull or base_preset == "RACING") else None,
        "customButtons": combo_buttons[:3],
    })


def fetch_better_xcloud_layouts(
    catalog_by_norm: dict[str, dict[str, Any]],
    github_token: str | None,
    max_files: int = 80,
) -> list[dict[str, Any]]:
    """Fetches MIT-licensed community touch layouts from redphx/better-xcloud."""
    headers: dict[str, str] = {}
    if github_token:
        headers["Authorization"] = f"Bearer {github_token}"

    branch_used = None
    layout_paths: list[str] = []
    for branch, tree_url in BETTER_XCLOUD_TREE_URLS:
        try:
            tree_data = http_get_json(tree_url, headers=headers, timeout=15)
        except Exception:
            continue
        entries = tree_data.get("tree") if isinstance(tree_data, dict) else None
        if not isinstance(entries, list):
            continue
        matched = [
            str(e["path"])
            for e in entries
            if isinstance(e, dict)
            and e.get("type") == "blob"
            and isinstance(e.get("path"), str)
            and e["path"].startswith("touch-layouts/layouts/")
            and e["path"].endswith(".json")
        ]
        if matched:
            branch_used = branch
            layout_paths = matched[:max_files]
            break

    if not branch_used or not layout_paths:
        return []

    profiles: list[dict[str, Any]] = []
    for path in layout_paths:
        stem = os.path.splitext(os.path.basename(path))[0]
        if not stem or stem.startswith(".") or stem in {"default", "generic", "index"}:
            continue
        raw_url = BETTER_XCLOUD_RAW_TEMPLATE.format(
            branch=branch_used,
            path=urllib.parse.quote(path, safe="/"),
        )
        try:
            tak_json = http_get_json(raw_url, timeout=10)
        except Exception:
            continue
        prof = parse_better_xcloud_tak_layout(tak_json, stem, catalog_by_norm)
        if prof:
            profiles.append(prof)
    return profiles


def _build_ai_prompt(batch: list[dict[str, Any]]) -> str:
    compact_games = [
        {
            "productId": g["productId"],
            "title": g["title"],
            "categories": g.get("categories", [])[:4],
            "hint": g.get("shortDescription", "")[:140],
        }
        for g in batch
    ]
    return (
        "You optimize virtual touchscreen Xbox gamepad layouts for mobile players on Xbox Cloud Gaming.\n"
        "For each game in the JSON array below, return a JSON object with a single key \"games\" containing "
        "an array of layout profiles (one per input game, matching productId).\n\n"
        "Strict rules:\n"
        "- genre MUST be one of: FPS, RACING, FIGHTING, SPORTS, RPG_STRATEGY, STANDARD\n"
        "- basePreset MUST be one of: STANDARD, FPS_PRO, RACING, FIGHTING, SPORTS, COMPACT\n"
        "- scales: object mapping ONLY keys from [btn_lt, btn_lb, btn_l3, btn_r3, btn_rb, btn_rt, "
        "left_stick, right_stick, dpad, abxy] to numbers between 0.80 and 1.32 (only include keys != 1.0)\n"
        "- hiddenButtons: optional array (max 2) of truly unused buttons ONLY from [btn_l3, btn_r3, dpad, right_stick]. "
        "NEVER hide btn_menu, btn_view, btn_xbox, left_stick, or abxy.\n"
        "- toggleButtons: optional array (max 2) ONLY from [btn_lt, btn_lb, btn_l3, btn_r3, btn_rb, btn_rt] "
        "(e.g. btn_l3 for sprint lock in shooters, btn_lt for ADS if helpful, or empty).\n"
        "- analogSwipeTriggers: boolean (true for racing games where progressive gas/brake helps, false otherwise).\n"
        "- customButtons: optional array (max 1) of helpful 2-button combo shortcuts using Xbox button indices "
        "(0=A, 1=B, 2=X, 3=Y, 4=LB, 5=RB, 6=LT, 7=RT, 10=L3, 11=R3), format {\"isRound\": true, \"buttons\": [4, 5]}.\n"
        "- Output STRICT valid JSON only, no markdown fences.\n\n"
        f"Input games:\n{json.dumps(compact_games, ensure_ascii=False)}"
    )


def _extract_json_object(text: str) -> dict[str, Any] | None:
    cleaned = text.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned)
        cleaned = re.sub(r"\s*```$", "", cleaned)
    try:
        parsed = json.loads(cleaned)
        if isinstance(parsed, dict):
            return parsed
        if isinstance(parsed, list):
            return {"games": parsed}
    except json.JSONDecodeError:
        match = re.search(r"\{.*\}", cleaned, flags=re.DOTALL)
        if match:
            try:
                parsed = json.loads(match.group(0))
                if isinstance(parsed, dict):
                    return parsed
            except json.JSONDecodeError:
                return None
    return None


def call_gemini_batch(batch: list[dict[str, Any]], api_key: str) -> tuple[list[dict[str, Any]], str] | None:
    prompt = _build_ai_prompt(batch)
    payload = {
        "contents": [{"parts": [{"text": prompt}]}],
        "generationConfig": {
            "temperature": 0.2,
            "responseMimeType": "application/json",
        },
    }
    headers = {"x-goog-api-key": api_key}
    for model in GEMINI_MODELS:
        url = GEMINI_ENDPOINT_TEMPLATE.format(model=model)
        try:
            resp = http_post_json(url, payload, headers=headers, timeout=40)
            candidates = resp.get("candidates") if isinstance(resp, dict) else None
            if not candidates:
                continue
            parts = candidates[0].get("content", {}).get("parts", [])
            text = "".join(str(p.get("text") or "") for p in parts if isinstance(p, dict))
            parsed = _extract_json_object(text)
            if parsed and isinstance(parsed.get("games"), list):
                return parsed["games"], f"Gemini ({model})"
        except urllib.error.HTTPError as exc:
            # Never print API keys or headers; only status code + model
            print(f"[AI] Gemini {model} HTTP {exc.code}", file=sys.stderr)
            continue
        except Exception as exc:
            print(f"[AI] Gemini {model} error: {type(exc).__name__}", file=sys.stderr)
            continue
    return None


def call_github_models_batch(batch: list[dict[str, Any]], github_token: str) -> tuple[list[dict[str, Any]], str] | None:
    prompt = _build_ai_prompt(batch)
    payload = {
        "model": GITHUB_MODELS_NAME,
        "temperature": 0.2,
        "response_format": {"type": "json_object"},
        "messages": [
            {"role": "system", "content": "Return strict valid JSON matching the requested schema."},
            {"role": "user", "content": prompt},
        ],
    }
    headers = {"Authorization": f"Bearer {github_token}"}
    try:
        resp = http_post_json(GITHUB_MODELS_ENDPOINT, payload, headers=headers, timeout=40)
        choices = resp.get("choices") if isinstance(resp, dict) else None
        if not choices:
            return None
        content = choices[0].get("message", {}).get("content", "")
        parsed = _extract_json_object(str(content))
        if parsed and isinstance(parsed.get("games"), list):
            return parsed["games"], f"GitHub Models ({GITHUB_MODELS_NAME})"
    except urllib.error.HTTPError as exc:
        print(f"[AI] GitHub Models HTTP {exc.code}", file=sys.stderr)
    except Exception as exc:
        print(f"[AI] GitHub Models error: {type(exc).__name__}", file=sys.stderr)
    return None


def enrich_games_with_ai(
    games_to_enrich: list[dict[str, Any]],
    gemini_api_key: str | None,
    github_token: str | None,
    batch_size: int = 10,
) -> tuple[list[dict[str, Any]], dict[str, int]]:
    results: list[dict[str, Any]] = []
    stats = {"gemini_ok": 0, "github_models_ok": 0, "failed_batches": 0}
    if not games_to_enrich:
        return results, stats
    if not gemini_api_key and not github_token:
        return results, stats

    by_pid = {g["productId"]: g for g in games_to_enrich}
    by_norm = {normalize_key(g["title"]): g for g in games_to_enrich}

    for i in range(0, len(games_to_enrich), batch_size):
        batch = games_to_enrich[i : i + batch_size]
        ai_out: tuple[list[dict[str, Any]], str] | None = None
        used_provider = ""

        if gemini_api_key:
            ai_out = call_gemini_batch(batch, gemini_api_key)
            if ai_out:
                used_provider = "gemini"
        if ai_out is None and github_token:
            ai_out = call_github_models_batch(batch, github_token)
            if ai_out:
                used_provider = "github_models"

        if ai_out is None:
            stats["failed_batches"] += 1
            continue

        raw_items, author_label = ai_out
        if used_provider == "gemini":
            stats["gemini_ok"] += 1
        else:
            stats["github_models_ok"] += 1

        for item in raw_items:
            if not isinstance(item, dict):
                continue
            pid = str(item.get("productId") or "").strip().upper()
            title_norm = normalize_key(str(item.get("title") or ""))
            src_game = by_pid.get(pid) or by_norm.get(title_norm)
            if not src_game:
                continue
            merged = dict(item)
            merged["productId"] = src_game["productId"]
            merged["title"] = src_game["title"]
            merged["source"] = "ai_github"
            merged["author"] = author_label
            merged["keys"] = [
                src_game["productId"].lower(),
                normalize_key(src_game["title"]),
                slugify_hyphen(src_game["title"]),
            ]
            clean = sanitize_profile(merged)
            if clean:
                results.append(clean)

        # Gentle pacing between batches
        if i + batch_size < len(games_to_enrich):
            time.sleep(1.5)

    return results, stats


def load_existing_catalog(path: str) -> dict[str, dict[str, Any]]:
    if not os.path.isfile(path):
        return {}
    try:
        with open(path, "r", encoding="utf-8") as f:
            data = json.load(f)
    except Exception:
        return {}
    games = data.get("games") if isinstance(data, dict) else None
    if not isinstance(games, list):
        return {}
    existing: dict[str, dict[str, Any]] = {}
    for entry in games:
        if not isinstance(entry, dict):
            continue
        clean = sanitize_profile(entry)
        if not clean:
            continue
        primary = clean.get("productId") or clean["keys"][0]
        existing[primary] = clean
    return existing


def source_priority(source: str) -> int:
    return {
        "community_better_xcloud": 3,
        "ai_github": 2,
        "genre_auto": 1,
    }.get(source, 0)


def run_self_test() -> None:
    # 1. Verify key normalization matches Kotlin normalizeGameLayoutKey
    assert normalize_key("Forza Horizon 5!") == "forza_horizon_5"
    assert normalize_key("Xbox Cloud Game") == ""

    # 2. Verify TAK conversion (combo buttons + toggle + essential button protection)
    sample_tak = {
        "name": "Forza Horizon 5",
        "author": "community_user",
        "content": {
            "left": {
                "inner": [{"type": "joystick", "axis": {"output": "leftJoystick"}}],
                "outer": [
                    {"type": "button", "action": "leftTrigger", "pull": True},
                    {"type": "button", "action": "leftBumper", "toggle": True},
                ],
            },
            "right": {
                "inner": [
                    {"type": "button", "action": "gamepadA"},
                    {"type": "button", "action": ["leftBumper", "rightBumper"]},
                ],
                "outer": [{"type": "button", "action": "rightTrigger", "pull": True}],
            },
        },
    }
    parsed = parse_better_xcloud_tak_layout(sample_tak, "forza-horizon-5", {})
    assert parsed is not None
    assert parsed["source"] == "community_better_xcloud"
    assert parsed["basePreset"] == "RACING"
    assert parsed["analogSwipeTriggers"] is True
    assert "btn_lb" in parsed.get("toggleButtons", [])
    assert parsed.get("customButtons") == [{"isRound": True, "buttons": [4, 5]}]
    for essential in PROTECTED_ESSENTIAL_NODES:
        assert essential not in parsed.get("hiddenButtons", [])

    # 3. Verify strict sanitizer clamps scales, drops essential hides & invalid indices
    dirty = {
        "productId": "BT5P2X999VH2",
        "title": "Fortnite",
        "source": "ai_github",
        "genre": "FPS",
        "basePreset": "FPS_PRO",
        "scales": {"btn_rt": 9.99, "btn_lt": 0.10, "evil_node": 1.2, "btn_a": 1.0},
        "hiddenButtons": ["btn_menu", "left_stick", "abxy", "btn_r3", "fake"],
        "toggleButtons": ["btn_l3", "btn_xbox", "left_stick"],
        "customButtons": [
            {"isRound": True, "buttons": [0, 99, -5, 4]},
            {"isRound": False, "buttons": [99]},
        ],
    }
    clean = sanitize_profile(dirty)
    assert clean is not None
    assert clean["scales"] == {"btn_rt": 1.4, "btn_lt": 0.75}
    assert clean["hiddenButtons"] == ["btn_r3"]
    assert clean["toggleButtons"] == ["btn_l3"]
    assert clean["customButtons"] == [{"isRound": True, "buttons": [0, 4]}]

    print("Self-test PASSED: normalization, TAK parser, and strict sanitizer verified.")


def write_summary(summary_path: str | None, stats: dict[str, Any]) -> None:
    if not summary_path:
        return
    lines = [
        "### Ravno Gamepad Layouts Update",
        f"- **Total profiles:** {stats['total']}",
        f"- **Community (Better xCloud MIT):** {stats['community']}",
        f"- **AI Optimized (Gemini / GitHub Models):** {stats['ai']}",
        f"- **Auto Genre Baseline:** {stats['genre_auto']}",
        f"- **AI batches succeeded:** Gemini={stats['gemini_ok']}, GitHub Models={stats['github_models_ok']}, Failed={stats['failed_batches']}",
    ]
    try:
        with open(summary_path, "a", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
    except Exception:
        pass


def main() -> int:
    parser = argparse.ArgumentParser(description="Build Ravno smart gamepad layouts catalog.")
    parser.add_argument("--output", default="docs/gamepad-layouts.json")
    parser.add_argument("--max-catalog-games", type=int, default=220)
    parser.add_argument("--max-community-files", type=int, default=80)
    parser.add_argument("--max-ai-games", type=int, default=30)
    parser.add_argument("--refresh-ai", action="store_true")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--summary-file", default=None)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()

    if args.self_test:
        run_self_test()
        return 0

    gemini_key = (os.environ.get("GEMINI_API_KEY") or "").strip() or None
    github_token = (os.environ.get("GITHUB_TOKEN") or "").strip() or None

    existing_map = load_existing_catalog(args.output)
    print(f"Loaded {len(existing_map)} existing cached profiles.")

    # 1. Fetch official Xbox Cloud catalog
    xbox_games = fetch_xbox_catalog(max_games=max(40, min(args.max_catalog_games, 400)))
    print(f"Fetched {len(xbox_games)} Xbox Cloud Gaming titles from Microsoft catalog.")

    catalog_by_norm: dict[str, dict[str, Any]] = {}
    for g in xbox_games:
        nk = normalize_key(g["title"])
        if nk:
            catalog_by_norm[nk] = g

    merged_by_id: dict[str, dict[str, Any]] = dict(existing_map)

    def upsert_profile(prof: dict[str, Any], allow_replace_same: bool = False) -> None:
        primary = prof.get("productId") or prof["keys"][0]
        prev = merged_by_id.get(primary)
        if prev is None:
            merged_by_id[primary] = prof
            return
        new_p = source_priority(prof["source"])
        old_p = source_priority(prev["source"])
        if new_p > old_p or (new_p == old_p and allow_replace_same):
            # Preserve merged keys so both productId and slug keep working
            merged_keys = list(dict.fromkeys(prof.get("keys", []) + prev.get("keys", [])))[:6]
            prof["keys"] = merged_keys
            if not prof.get("productId") and prev.get("productId"):
                prof["productId"] = prev["productId"]
            merged_by_id[primary] = prof

    # 2. Import MIT community layouts from Better xCloud
    community_profiles = fetch_better_xcloud_layouts(
        catalog_by_norm=catalog_by_norm,
        github_token=github_token,
        max_files=max(10, min(args.max_community_files, 150)),
    )
    print(f"Imported {len(community_profiles)} community layouts from Better xCloud.")
    for cp in community_profiles:
        upsert_profile(cp, allow_replace_same=True)

    # 3. Pick top popular Xbox Cloud titles not yet covered by Community/AI
    candidates_for_ai: list[dict[str, Any]] = []
    for g in xbox_games:
        pid = g["productId"]
        norm = normalize_key(g["title"])
        prev = merged_by_id.get(pid) or merged_by_id.get(norm)
        if prev:
            if prev["source"] == "community_better_xcloud":
                continue
            if prev["source"] == "ai_github" and not args.refresh_ai:
                continue
        candidates_for_ai.append(g)
        if len(candidates_for_ai) >= max(0, min(args.max_ai_games, 80)):
            break

    ai_profiles, ai_stats = enrich_games_with_ai(
        games_to_enrich=candidates_for_ai,
        gemini_api_key=gemini_key,
        github_token=github_token,
        batch_size=10,
    )
    print(
        f"AI enriched {len(ai_profiles)} games "
        f"(Gemini batches={ai_stats['gemini_ok']}, GitHub Models batches={ai_stats['github_models_ok']}, "
        f"failed={ai_stats['failed_batches']})."
    )
    for ap in ai_profiles:
        upsert_profile(ap, allow_replace_same=True)

    # 4. Ensure remaining popular Xbox Cloud games at least have verified genre profiles
    for g in xbox_games:
        pid = g["productId"]
        if pid in merged_by_id:
            continue
        genre = detect_genre(g["title"], g.get("categories"), set(g.get("siglGenres", [])))
        if genre == "STANDARD":
            continue
        baseline = sanitize_profile({
            "productId": pid,
            "title": g["title"],
            "keys": [pid.lower(), normalize_key(g["title"]), slugify_hyphen(g["title"])],
            "source": "genre_auto",
            "genre": genre,
            "basePreset": preset_for_genre(genre),
            "scales": default_scales_for_genre(genre),
            "analogSwipeTriggers": True if genre == "RACING" else None,
        })
        if baseline:
            upsert_profile(baseline, allow_replace_same=False)

    final_games = sorted(
        merged_by_id.values(),
        key=lambda p: (-source_priority(p["source"]), p.get("title", "").lower()),
    )

    if not final_games:
        print("ERROR: Produced 0 profiles; refusing to overwrite existing catalog.", file=sys.stderr)
        return 1

    count_community = sum(1 for p in final_games if p["source"] == "community_better_xcloud")
    count_ai = sum(1 for p in final_games if p["source"] == "ai_github")
    count_genre = sum(1 for p in final_games if p["source"] == "genre_auto")

    output_doc = {
        "schemaVersion": 1,
        "updatedAt": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "sources": [
            "Better xCloud (MIT)",
            "Gemini API / GitHub Models",
            "Microsoft Game Pass Catalog",
        ],
        "stats": {
            "total": len(final_games),
            "community": count_community,
            "ai": count_ai,
            "genreAuto": count_genre,
        },
        "games": final_games,
    }

    summary_stats = {
        "total": len(final_games),
        "community": count_community,
        "ai": count_ai,
        "genre_auto": count_genre,
        **ai_stats,
    }
    write_summary(args.summary_file, summary_stats)

    if args.dry_run:
        print(f"Dry run complete: {len(final_games)} profiles ready (not written).")
        return 0

    out_dir = os.path.dirname(args.output)
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)
    with open(args.output, "w", encoding="utf-8") as f:
        json.dump(output_doc, f, ensure_ascii=False, indent=2)
        f.write("\n")

    print(
        f"Wrote {args.output}: total={len(final_games)} "
        f"(community={count_community}, ai={count_ai}, genre_auto={count_genre})."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
