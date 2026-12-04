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

Every output profile passes strict safety validation (schemaVersion 2) before being written:
  - Scales clamped to [0.50, 1.80]; opacities clamped to [0.25, 1.00]
  - Ratio offsets clamped to [-0.80, 0.80] inside screen bounds [0.04, 0.96] with major overlap checks
  - Default Xbox buttons are NEVER hidden in auto baselines; system buttons (`btn_menu`, `btn_view`, `btn_xbox`) are strictly protected
  - Only valid Ravno node IDs, max 4 custom buttons, max 25 configured nodes, and total JSON <= 1.5MB
  - Existing valid entries are preserved and v1 genre_auto entries auto-upgrade to v2
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import math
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

SCHEMA_VERSION = 2
MAX_JSON_BYTES = 1_500_000
MIN_SCALE = 0.50
MAX_SCALE = 1.80
MIN_OPACITY = 0.25
MAX_OPACITY = 1.00
MAX_OFFSET_RATIO = 0.80
MIN_MAJOR_NODE_DISTANCE = 0.065
MAX_CUSTOM_BUTTONS = 4
MAX_HIDDEN_BUTTONS = 6
MAX_NODES_PER_PROFILE = 25

STANDARD_NODE_IDS = {
    "btn_lt", "btn_lb", "btn_l3", "btn_r3", "btn_rb", "btn_rt",
    "btn_view", "btn_xbox", "btn_menu",
    "left_stick", "right_stick", "dpad",
    "dpad_up", "dpad_down", "dpad_left", "dpad_right",
    "abxy", "btn_a", "btn_b", "btn_x", "btn_y",
}

CUSTOM_NODE_IDS = {"custom_1", "custom_2", "custom_3", "custom_4"}
ALLOWED_NODE_IDS = STANDARD_NODE_IDS | CUSTOM_NODE_IDS

SYSTEM_PROTECTED_NODES = {"btn_menu", "btn_view", "btn_xbox"}
CORE_PLAY_PROTECTED_NODES = {"left_stick", "abxy"}
PROTECTED_ESSENTIAL_NODES = SYSTEM_PROTECTED_NODES | CORE_PLAY_PROTECTED_NODES

TOGGLE_ELIGIBLE_NODES = {
    "btn_lt", "btn_lb", "btn_l3", "btn_r3", "btn_rb", "btn_rt",
    "btn_a", "btn_b", "btn_x", "btn_y",
    "custom_1", "custom_2", "custom_3", "custom_4",
}

MAJOR_OVERLAP_CHECK_NODES = {
    "btn_lt", "btn_rt", "left_stick", "right_stick", "dpad", "abxy",
    "custom_1", "custom_2", "custom_3", "custom_4",
}

DEFAULT_NODE_ANCHORS: dict[str, tuple[float, float]] = {
    "btn_lt": (0.08, 0.09),
    "btn_lb": (0.17, 0.09),
    "btn_l3": (0.25, 0.09),
    "btn_r3": (0.75, 0.09),
    "btn_rb": (0.83, 0.09),
    "btn_rt": (0.92, 0.09),
    "btn_view": (0.39, 0.06),
    "btn_xbox": (0.48, 0.06),
    "btn_menu": (0.57, 0.06),
    "left_stick": (0.11, 0.78),
    "dpad": (0.26, 0.80),
    "dpad_up": (0.26, 0.72),
    "dpad_down": (0.26, 0.88),
    "dpad_left": (0.21, 0.80),
    "dpad_right": (0.31, 0.80),
    "right_stick": (0.74, 0.80),
    "abxy": (0.89, 0.78),
    "btn_y": (0.89, 0.66),
    "btn_a": (0.89, 0.90),
    "btn_x": (0.83, 0.78),
    "btn_b": (0.95, 0.78),
    "custom_1": (0.50, 0.50),
    "custom_2": (0.50, 0.50),
    "custom_3": (0.50, 0.50),
    "custom_4": (0.50, 0.50),
}

VALID_PRESETS = {"STANDARD", "FPS_PRO", "RACING", "FIGHTING", "SPORTS", "COMPACT"}
VALID_GENRES = {
    "FPS",
    "ACTION_ADVENTURE",
    "NARRATIVE",
    "RACING",
    "FIGHTING",
    "SPORTS",
    "RPG",
    "STRATEGY",
    "SIMULATION",
    "PLATFORMER",
    "SURVIVAL",
    "HORROR_STEALTH",
    "STANDARD",
}
VALID_SOURCES = {"community_better_xcloud", "ai_github", "genre_auto"}
VALID_PRESS_MODES = {"NORMAL", "TOGGLE_HOLD", "TURBO"}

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

NARRATIVE_KEYWORDS = (
    "tell me why", "life is strange", "as dusk falls", "walking dead", "firewatch",
    "road 96", "pentiment", "citizen sleeper", "still wakes the deep", "hellblade",
    "telltale", "wolf among us", "detroit", "heavy rain", "beyond two souls",
    "what remains", "edith finch", "oxenfree", "coffee talk", "kentucky route",
    "return to grace", "open roads", "harold halibut", "dordogne", "venba",
    "a short hike", "unpacking", "gris", "soma",
)
RACING_KEYWORDS = (
    "forza", "need for speed", "nfs", "dirt", "f1 ", "f1-", "f1_", "grid",
    "wreckfest", "burnout", "asphalt", "hot wheels", "motogp", "the crew",
    "rally", "drift", "racing", "motorsport", "nascar", "gran turismo",
    "assetto", "carx", "wrc", "art of rally",
)
FIGHTING_KEYWORDS = (
    "mortal kombat", "street fighter", "tekken", "injustice", "killer instinct",
    "guilty gear", "fighterz", "soulcalibur", "king of fighters", "brawlhalla",
    "fighting", "boxing", "ufc", "wwe", "gang beasts", "party animals",
    "multiversus", "sifu",
)
SPORTS_KEYWORDS = (
    "fifa", "ea sports fc", "fc 24", "fc 25", "fc 26", "nba 2k", "madden",
    "nhl ", "mlb ", "pga tour", "rocket league", "efootball", "football",
    "soccer", "tennis", "golf", "descenders", "riders republic", "skate",
    "steep", "rematch", "topspin",
)
HORROR_STEALTH_KEYWORDS = (
    "resident evil", "dead space", "outlast", "amnesia", "hitman", "splinter cell",
    "metal gear", "alan wake", "silent hill", "alien isolation", "plague tale",
    "evil within", "phasmophobia", "dead by daylight", "texas chain saw",
    "little nightmares", "scorn", "signalis", "bramble", "layers of fear",
    "aragami", "thief", "dishonored",
)
PLATFORMER_KEYWORDS = (
    "hollow knight", "ori and", "ori ", "celeste", "dead cells", "cuphead",
    "crash bandicoot", "spyro", "limbo", "inside", "rayman", "sonic",
    "psychonauts", "super meat boy", "super lucky", "banjo", "shovel knight",
    "blasphemous", "nine sols", "prince of persia the lost crown", "neon white",
    "hi-fi rush", "hi fi rush", "it takes two", "split fiction", "unravel",
    "human fall flat", "fall guys", "minecraft dungeons", "lego ",
)
SURVIVAL_KEYWORDS = (
    "minecraft", "palworld", "ark:", "ark ", "sea of thieves", "grounded",
    "valheim", "subnautica", "no man's sky", "no mans sky", "state of decay",
    "dayz", "rust", "7 days", "terraria", "don't starve", "dont starve",
    "core keeper", "raft", "conan exiles", "stranded deep", "green hell",
    "the long dark", "medieval dynasty", "astroneer", "deep rock",
)
STRATEGY_KEYWORDS = (
    "age of empires", "age of mythology", "halo wars", "civilization", "stellaris",
    "frostpunk", "crusader kings", "manor lords", "xcom", "balatro", "slay the spire",
    "monster train", "football manager", "gears tactics", "wargroove",
    "into the breach", "wildfrost", "inscryption", "wartales", "total war",
    "company of heroes", "command & conquer", "dungeon of the endless", "darkest dungeon",
)
SIMULATION_KEYWORDS = (
    "flight simulator", "farming simulator", "cities: skylines", "cities skylines",
    "powerwash", "house flipper", "two point", "the sims", "snowrunner", "mudrunner",
    "expeditions", "lawn mowing", "car mechanic", "train sim", "bus simulator",
    "stardew", "coral island", "my time at", "slime rancher", "goat simulator",
    "jurassic world evolution", "planet coaster", "planet zoo", "f1 manager",
)
FPS_KEYWORDS = (
    "fortnite", "halo", "call of duty", "warzone", "black ops", "modern warfare",
    "battlefield", "doom", "apex", "overwatch", "rainbow six", "sniper",
    "far cry", "gears", "destiny", "titanfall", "wolfenstein", "borderlands",
    "pubg", "crysis", "metro", "stalker", "payday", "insurgency", "hell let loose",
    "valorant", "counter strike", "shooter", "quake", "atomic heart", "deathloop",
    "prey", "high on life", "robocop", "the finals", "remnant", "back 4 blood",
    "left 4 dead", "world war z", "zombie army", "ready or not", "star wars battlefront",
)
RPG_KEYWORDS = (
    "starfield", "skyrim", "oblivion", "morrowind", "persona", "diablo", "octopath",
    "baldur", "sea of stars", "final fantasy", "metaphor", "expedition 33",
    "dragon age", "mass effect", "witcher", "fallout", "pillars of eternity",
    "wasteland", "chained echoes", "avowed", "outer worlds", "cyberpunk",
    "elden ring", "dark souls", "lies of p", "lords of the fallen", "monster hunter",
    "ni no kuni", "tales of", "yakuza like a dragon", "kingdom come", "dragons dogma",
    "hogwarts legacy", "mount & blade", "fable",
)
ACTION_ADVENTURE_KEYWORDS = (
    "grand theft auto", "gta", "red dead", "assassin", "tomb raider", "batman",
    "watch dogs", "control", "star wars jedi", "jedi", "indiana jones", "yakuza",
    "like a dragon", "mafia", "saints row", "just cause", "sleeping dogs", "hades",
    "devil may cry", "ninja gaiden", "sekiro", "shadow of war", "shadow of mordor",
    "quantum break", "sunset overdrive", "immortals fenyx", "south of midnight",
    "atlas fallen", "evil west", "gotham knights", "guardians of the galaxy",
    "marvel", "vampire survivors",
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


def normalize_genre_code(raw: str | None) -> str:
    code = str(raw or "STANDARD").strip().upper()
    if code in VALID_GENRES:
        return code
    return {
        "SHOOTER": "FPS",
        "ACTION": "ACTION_ADVENTURE",
        "ADVENTURE": "ACTION_ADVENTURE",
        "OPEN_WORLD": "ACTION_ADVENTURE",
        "STORY": "NARRATIVE",
        "INTERACTIVE": "NARRATIVE",
        "DRIVING": "RACING",
        "RPG_STRATEGY": "RPG",
        "ROLE_PLAYING": "RPG",
        "CARD": "STRATEGY",
        "TACTICS": "STRATEGY",
        "SIM": "SIMULATION",
        "COMPACT": "SIMULATION",
        "PLATFORM": "PLATFORMER",
        "2D": "PLATFORMER",
        "INDIE": "PLATFORMER",
        "FAMILY": "PLATFORMER",
        "SANDBOX": "SURVIVAL",
        "CRAFTING": "SURVIVAL",
        "HORROR": "HORROR_STEALTH",
        "STEALTH": "HORROR_STEALTH",
    }.get(code, "STANDARD")


def preset_for_genre(genre: str) -> str:
    g = normalize_genre_code(genre)
    return {
        "FPS": "FPS_PRO",
        "RACING": "RACING",
        "FIGHTING": "FIGHTING",
        "SPORTS": "SPORTS",
        "RPG": "COMPACT",
        "STRATEGY": "COMPACT",
        "NARRATIVE": "COMPACT",
        "SIMULATION": "COMPACT",
        "ACTION_ADVENTURE": "STANDARD",
        "PLATFORMER": "STANDARD",
        "SURVIVAL": "STANDARD",
        "HORROR_STEALTH": "STANDARD",
        "STANDARD": "STANDARD",
    }.get(g, "STANDARD")


def _positions_to_offsets(positions: dict[str, tuple[float, float]]) -> dict[str, list[float]]:
    out: dict[str, list[float]] = {}
    for node_id, (tx, ty) in positions.items():
        anchor = DEFAULT_NODE_ANCHORS.get(node_id)
        if anchor is None:
            continue
        dx = round(tx - anchor[0], 3)
        dy = round(ty - anchor[1], 3)
        if abs(dx) >= 0.004 or abs(dy) >= 0.004:
            out[node_id] = [dx, dy]
    return out


def default_profile_for_genre(genre: str) -> dict[str, Any]:
    """Returns verified 13-genre v2 layout baseline matching docs/gamepad-research.md & GamepadGenreFingerProfiles.kt."""
    g = normalize_genre_code(genre)
    if g == "FPS":
        # Default 4-finger claw FPS baseline (CODM / PUBG / Apex / Halo)
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.12, 0.75),
                "dpad": (0.28, 0.84),
                "right_stick": (0.70, 0.77),
                "btn_b": (0.92, 0.86),
                "btn_a": (0.92, 0.67),
                "btn_x": (0.82, 0.52),
                "btn_y": (0.93, 0.48),
                "btn_lt": (0.09, 0.16),
                "btn_lb": (0.23, 0.16),
                "btn_l3": (0.25, 0.35),
                "btn_rt": (0.91, 0.16),
                "btn_rb": (0.77, 0.16),
                "btn_r3": (0.75, 0.35),
            }),
            "scales": {
                "left_stick": 1.02, "right_stick": 1.08, "dpad": 0.74,
                "btn_lt": 1.04, "btn_rt": 1.06, "btn_lb": 0.94, "btn_rb": 0.94,
                "btn_l3": 0.90, "btn_r3": 0.92,
                "btn_a": 1.02, "btn_b": 1.02, "btn_x": 0.94, "btn_y": 0.90,
            },
            "opacities": {"dpad": 0.55},
            "abxySplit": True,
            "behaviors": {
                "btn_lt": {"widthScale": 1.22, "heightScale": 1.12},
                "btn_rt": {"widthScale": 1.26, "heightScale": 1.16},
                "btn_lb": {"widthScale": 1.08, "heightScale": 0.88},
                "btn_rb": {"widthScale": 1.08, "heightScale": 0.88},
                "btn_l3": {"widthScale": 1.04, "heightScale": 0.86},
                "btn_r3": {"widthScale": 1.06, "heightScale": 0.88},
                "btn_a": {"widthScale": 1.14, "heightScale": 0.92},
                "btn_b": {"widthScale": 1.16, "heightScale": 0.92},
                "btn_x": {"widthScale": 1.04, "heightScale": 0.90},
                "btn_y": {"widthScale": 0.98, "heightScale": 0.88},
            },
        }
    if g == "RACING":
        # Default 2-finger racing dashboard with tall analog pedals (LT left, RT bottom-right)
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.13, 0.73),
                "dpad": (0.30, 0.84),
                "right_stick": (0.56, 0.85),
                "btn_lt": (0.08, 0.39),
                "btn_lb": (0.20, 0.37),
                "btn_l3": (0.29, 0.51),
                "btn_rt": (0.93, 0.72),
                "btn_rb": (0.92, 0.41),
                "btn_r3": (0.70, 0.49),
                "btn_a": (0.79, 0.85),
                "btn_b": (0.80, 0.64),
                "btn_x": (0.69, 0.72),
                "btn_y": (0.80, 0.45),
            }),
            "scales": {
                "left_stick": 1.10, "right_stick": 0.68, "dpad": 0.72,
                "btn_lt": 1.02, "btn_rt": 1.04, "btn_lb": 0.90, "btn_rb": 0.90,
                "btn_l3": 0.76, "btn_r3": 0.76,
                "btn_a": 1.04, "btn_b": 1.00, "btn_x": 0.96, "btn_y": 0.90,
            },
            "opacities": {"right_stick": 0.42, "dpad": 0.50, "btn_l3": 0.46, "btn_r3": 0.46},
            "abxySplit": True,
            "analogSwipeTriggers": True,
            "behaviors": {
                "btn_lt": {"analogSwipe": True, "widthScale": 1.04, "heightScale": 1.48},
                "btn_rt": {"analogSwipe": True, "widthScale": 1.08, "heightScale": 1.54},
                "btn_lb": {"widthScale": 1.04, "heightScale": 0.84},
                "btn_rb": {"widthScale": 1.04, "heightScale": 0.84},
                "btn_l3": {"widthScale": 0.94, "heightScale": 0.80},
                "btn_r3": {"widthScale": 0.94, "heightScale": 0.80},
                "btn_a": {"widthScale": 1.22, "heightScale": 0.92},
                "btn_b": {"widthScale": 1.16, "heightScale": 0.90},
                "btn_x": {"widthScale": 1.08, "heightScale": 0.88},
                "btn_y": {"widthScale": 0.98, "heightScale": 0.86},
            },
        }
    if g == "FIGHTING":
        # Default 2-finger arcade 6-button grid + outer-left D-Pad + custom_3 (X+A) & custom_4 (Y+B)
        return {
            "offsets": _positions_to_offsets({
                "dpad": (0.12, 0.74),
                "left_stick": (0.29, 0.83),
                "right_stick": (0.57, 0.85),
                "btn_lt": (0.08, 0.40),
                "btn_lb": (0.20, 0.40),
                "btn_l3": (0.29, 0.52),
                "btn_r3": (0.70, 0.32),
                "btn_x": (0.73, 0.64),
                "btn_y": (0.83, 0.64),
                "btn_rb": (0.93, 0.64),
                "btn_a": (0.73, 0.84),
                "btn_b": (0.83, 0.84),
                "btn_rt": (0.93, 0.84),
                "custom_3": (0.76, 0.45),
                "custom_4": (0.90, 0.45),
            }),
            "scales": {
                "dpad": 1.16, "left_stick": 0.70, "right_stick": 0.64,
                "btn_x": 1.02, "btn_y": 1.02, "btn_a": 1.02, "btn_b": 1.02,
                "btn_rb": 0.96, "btn_rt": 0.96, "btn_lt": 0.90, "btn_lb": 0.90,
                "btn_l3": 0.74, "btn_r3": 0.74, "custom_3": 0.92, "custom_4": 0.92,
            },
            "opacities": {"left_stick": 0.45, "right_stick": 0.40, "btn_l3": 0.44, "btn_r3": 0.44},
            "abxySplit": True,
            "behaviors": {
                "btn_x": {"widthScale": 1.10, "heightScale": 0.94},
                "btn_y": {"widthScale": 1.10, "heightScale": 0.94},
                "btn_a": {"widthScale": 1.10, "heightScale": 0.94},
                "btn_b": {"widthScale": 1.10, "heightScale": 0.94},
                "btn_rb": {"widthScale": 0.98, "heightScale": 1.02},
                "btn_rt": {"widthScale": 0.96, "heightScale": 1.00},
                "btn_lt": {"widthScale": 0.98, "heightScale": 0.86},
                "btn_lb": {"widthScale": 0.98, "heightScale": 0.86},
                "btn_l3": {"widthScale": 0.92, "heightScale": 0.78},
                "btn_r3": {"widthScale": 0.92, "heightScale": 0.78},
                "custom_3": {"widthScale": 1.04, "heightScale": 0.86},
                "custom_4": {"widthScale": 1.04, "heightScale": 0.86},
            },
            "customButtons": [
                {"id": "custom_3", "isRound": False, "buttons": [0, 2]},
                {"id": "custom_4", "isRound": False, "buttons": [1, 3]},
            ],
        }
    if g == "SPORTS":
        # Default 2-finger sports fan + RT Sprint TOGGLE_HOLD across all finger counts
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.12, 0.74),
                "dpad": (0.28, 0.84),
                "right_stick": (0.63, 0.82),
                "btn_lt": (0.08, 0.40),
                "btn_lb": (0.21, 0.40),
                "btn_l3": (0.29, 0.53),
                "btn_rt": (0.92, 0.41),
                "btn_rb": (0.79, 0.35),
                "btn_r3": (0.70, 0.50),
                "btn_a": (0.87, 0.85),
                "btn_b": (0.94, 0.64),
                "btn_x": (0.77, 0.72),
                "btn_y": (0.82, 0.52),
            }),
            "scales": {
                "left_stick": 1.06, "right_stick": 0.82, "dpad": 0.74,
                "btn_rt": 1.04, "btn_lt": 0.98, "btn_lb": 0.94, "btn_rb": 0.94,
                "btn_a": 1.06, "btn_b": 1.04, "btn_x": 0.98, "btn_y": 0.98,
                "btn_l3": 0.78, "btn_r3": 0.78,
            },
            "opacities": {"dpad": 0.52, "btn_l3": 0.48, "btn_r3": 0.48, "right_stick": 0.78},
            "abxySplit": True,
            "toggleButtons": ["btn_rt"],
            "behaviors": {
                "btn_rt": {"pressMode": "TOGGLE_HOLD", "widthScale": 1.20, "heightScale": 0.92},
                "btn_lt": {"widthScale": 1.14, "heightScale": 0.92},
                "btn_lb": {"widthScale": 1.08, "heightScale": 0.88},
                "btn_rb": {"widthScale": 1.08, "heightScale": 0.88},
                "btn_l3": {"widthScale": 0.96, "heightScale": 0.80},
                "btn_r3": {"widthScale": 0.96, "heightScale": 0.80},
                "btn_a": {"widthScale": 1.20, "heightScale": 0.94},
                "btn_b": {"widthScale": 1.16, "heightScale": 0.94},
                "btn_x": {"widthScale": 1.06, "heightScale": 0.92},
                "btn_y": {"widthScale": 1.04, "heightScale": 0.90},
            },
        }
    if g == "ACTION_ADVENTURE":
        # Default 3-finger (left index LT/LB claw, right thumb action fan)
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.12, 0.75),
                "dpad": (0.28, 0.82),
                "right_stick": (0.68, 0.78),
                "btn_lt": (0.09, 0.16),
                "btn_lb": (0.23, 0.16),
                "btn_l3": (0.26, 0.50),
                "btn_rt": (0.91, 0.32),
                "btn_rb": (0.78, 0.31),
                "btn_r3": (0.70, 0.49),
                "btn_a": (0.86, 0.86),
                "btn_b": (0.94, 0.68),
                "btn_x": (0.81, 0.62),
                "btn_y": (0.91, 0.48),
            }),
            "scales": {
                "left_stick": 1.04, "right_stick": 1.00, "dpad": 0.84,
                "btn_lt": 1.00, "btn_rt": 1.04, "btn_lb": 0.98, "btn_rb": 1.02,
                "btn_l3": 0.86, "btn_r3": 0.90,
                "btn_a": 1.02, "btn_b": 1.04, "btn_x": 1.00, "btn_y": 0.96,
            },
            "opacities": {"dpad": 0.70, "btn_l3": 0.75, "btn_r3": 0.85},
            "abxySplit": True,
            "behaviors": {
                "btn_lt": {"widthScale": 1.20, "heightScale": 1.12},
                "btn_rt": {"widthScale": 1.18, "heightScale": 0.92},
                "btn_lb": {"widthScale": 1.06, "heightScale": 0.90},
                "btn_rb": {"widthScale": 1.12, "heightScale": 0.94},
                "btn_l3": {"widthScale": 1.04, "heightScale": 0.84},
                "btn_r3": {"widthScale": 1.06, "heightScale": 0.86},
                "btn_a": {"widthScale": 1.14, "heightScale": 0.94},
                "btn_b": {"widthScale": 1.18, "heightScale": 0.94},
                "btn_x": {"widthScale": 1.08, "heightScale": 0.92},
                "btn_y": {"widthScale": 1.02, "heightScale": 0.90},
            },
        }
    if g == "PLATFORMER":
        # Default 2-finger platformer (X+A thumb-slide pair + lowered RT/RB)
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.11, 0.74),
                "dpad": (0.28, 0.77),
                "right_stick": (0.61, 0.84),
                "btn_lt": (0.08, 0.40),
                "btn_lb": (0.20, 0.40),
                "btn_l3": (0.29, 0.52),
                "btn_rt": (0.92, 0.42),
                "btn_rb": (0.79, 0.40),
                "btn_r3": (0.70, 0.52),
                "btn_x": (0.77, 0.80),
                "btn_a": (0.89, 0.85),
                "btn_y": (0.80, 0.58),
                "btn_b": (0.93, 0.63),
            }),
            "scales": {
                "left_stick": 0.96, "dpad": 1.06, "right_stick": 0.68,
                "btn_rt": 1.02, "btn_rb": 0.98, "btn_lt": 0.94, "btn_lb": 0.94,
                "btn_l3": 0.76, "btn_r3": 0.76,
                "btn_a": 1.06, "btn_x": 1.04, "btn_b": 0.96, "btn_y": 0.94,
            },
            "opacities": {"right_stick": 0.44, "btn_l3": 0.48, "btn_r3": 0.48},
            "abxySplit": True,
            "behaviors": {
                "btn_a": {"widthScale": 1.22, "heightScale": 0.96},
                "btn_x": {"widthScale": 1.18, "heightScale": 0.94},
                "btn_b": {"widthScale": 1.06, "heightScale": 0.90},
                "btn_y": {"widthScale": 1.02, "heightScale": 0.88},
                "btn_rt": {"widthScale": 1.18, "heightScale": 0.92},
                "btn_rb": {"widthScale": 1.10, "heightScale": 0.90},
                "btn_lt": {"widthScale": 1.14, "heightScale": 0.88},
                "btn_lb": {"widthScale": 1.02, "heightScale": 0.86},
            },
        }
    if g == "RPG":
        # Default 2-finger RPG (clear D-Pad, wide LB/RB tabs, open skill fan)
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.11, 0.77),
                "dpad": (0.27, 0.78),
                "right_stick": (0.67, 0.81),
                "btn_lt": (0.08, 0.40),
                "btn_lb": (0.21, 0.40),
                "btn_l3": (0.29, 0.53),
                "btn_rt": (0.92, 0.33),
                "btn_rb": (0.79, 0.33),
                "btn_r3": (0.70, 0.49),
                "btn_a": (0.89, 0.86),
                "btn_x": (0.80, 0.70),
                "btn_y": (0.84, 0.51),
                "btn_b": (0.94, 0.65),
            }),
            "scales": {
                "left_stick": 0.96, "right_stick": 0.94, "dpad": 0.96,
                "btn_lb": 1.00, "btn_rb": 1.00, "btn_lt": 0.98, "btn_rt": 0.98,
                "btn_l3": 0.84, "btn_r3": 0.84,
                "btn_a": 1.04, "btn_b": 1.00, "btn_x": 0.98, "btn_y": 0.96,
            },
            "opacities": {"dpad": 0.92, "btn_l3": 0.60, "btn_r3": 0.60},
            "abxySplit": True,
            "behaviors": {
                "btn_lt": {"widthScale": 1.14, "heightScale": 0.92},
                "btn_rt": {"widthScale": 1.14, "heightScale": 0.92},
                "btn_lb": {"widthScale": 1.16, "heightScale": 0.88},
                "btn_rb": {"widthScale": 1.16, "heightScale": 0.88},
                "btn_l3": {"widthScale": 1.02, "heightScale": 0.82},
                "btn_r3": {"widthScale": 1.02, "heightScale": 0.82},
                "btn_a": {"widthScale": 1.16, "heightScale": 0.94},
                "btn_b": {"widthScale": 1.14, "heightScale": 0.92},
                "btn_x": {"widthScale": 1.08, "heightScale": 0.92},
                "btn_y": {"widthScale": 1.04, "heightScale": 0.90},
            },
        }
    if g == "NARRATIVE":
        # Default 2-finger cinematic narrative (clear lower-center subtitle corridor, dimmed secondary controls)
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.09, 0.78),
                "dpad": (0.24, 0.85),
                "right_stick": (0.72, 0.84),
                "btn_lt": (0.08, 0.40),
                "btn_lb": (0.21, 0.40),
                "btn_l3": (0.29, 0.53),
                "btn_rt": (0.92, 0.33),
                "btn_rb": (0.79, 0.33),
                "btn_r3": (0.70, 0.49),
                "btn_y": (0.90, 0.49),
                "btn_x": (0.84, 0.67),
                "btn_b": (0.95, 0.67),
                "btn_a": (0.90, 0.86),
            }),
            "scales": {
                "left_stick": 0.88, "right_stick": 0.80, "dpad": 0.74,
                "btn_lt": 0.90, "btn_rt": 0.90, "btn_lb": 0.88, "btn_rb": 0.88,
                "btn_l3": 0.76, "btn_r3": 0.76,
                "btn_a": 1.02, "btn_b": 0.98, "btn_x": 0.96, "btn_y": 0.96,
            },
            "opacities": {
                "dpad": 0.45, "btn_l3": 0.40, "btn_r3": 0.40,
                "btn_lb": 0.58, "btn_rb": 0.58, "btn_lt": 0.68, "btn_rt": 0.68,
                "left_stick": 0.72, "right_stick": 0.72,
            },
            "abxySplit": True,
            "behaviors": {
                "btn_lt": {"widthScale": 1.14, "heightScale": 0.82},
                "btn_rt": {"widthScale": 1.14, "heightScale": 0.82},
                "btn_lb": {"widthScale": 0.98, "heightScale": 0.80},
                "btn_rb": {"widthScale": 0.98, "heightScale": 0.80},
                "btn_l3": {"widthScale": 0.94, "heightScale": 0.76},
                "btn_r3": {"widthScale": 0.94, "heightScale": 0.76},
                "btn_a": {"widthScale": 1.18, "heightScale": 0.88},
                "btn_b": {"widthScale": 1.12, "heightScale": 0.88},
                "btn_x": {"widthScale": 1.04, "heightScale": 0.88},
                "btn_y": {"widthScale": 1.02, "heightScale": 0.86},
            },
        }
    if g == "STRATEGY":
        # Default 2-finger strategy/card (tucked outer corners preserving board/hand + wide LB/RB)
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.09, 0.80),
                "dpad": (0.25, 0.84),
                "right_stick": (0.71, 0.84),
                "btn_lt": (0.08, 0.40),
                "btn_lb": (0.21, 0.40),
                "btn_l3": (0.29, 0.53),
                "btn_rt": (0.92, 0.33),
                "btn_rb": (0.79, 0.33),
                "btn_r3": (0.70, 0.49),
                "btn_x": (0.84, 0.68),
                "btn_y": (0.94, 0.68),
                "btn_a": (0.84, 0.87),
                "btn_b": (0.94, 0.87),
            }),
            "scales": {
                "left_stick": 0.88, "right_stick": 0.84, "dpad": 0.90,
                "btn_lb": 1.02, "btn_rb": 1.02, "btn_lt": 0.92, "btn_rt": 0.92,
                "btn_l3": 0.80, "btn_r3": 0.80,
                "btn_a": 1.00, "btn_b": 0.96, "btn_x": 0.94, "btn_y": 0.94,
            },
            "opacities": {"btn_l3": 0.48, "btn_r3": 0.48, "btn_lt": 0.62, "btn_rt": 0.62},
            "abxySplit": True,
            "behaviors": {
                "btn_lb": {"widthScale": 1.18, "heightScale": 0.86},
                "btn_rb": {"widthScale": 1.18, "heightScale": 0.86},
                "btn_lt": {"widthScale": 1.14, "heightScale": 0.84},
                "btn_rt": {"widthScale": 1.14, "heightScale": 0.84},
                "btn_l3": {"widthScale": 0.96, "heightScale": 0.78},
                "btn_r3": {"widthScale": 0.96, "heightScale": 0.78},
                "btn_a": {"widthScale": 1.14, "heightScale": 0.88},
                "btn_b": {"widthScale": 1.12, "heightScale": 0.88},
                "btn_x": {"widthScale": 1.04, "heightScale": 0.86},
                "btn_y": {"widthScale": 1.04, "heightScale": 0.86},
            },
        }
    if g == "SIMULATION":
        # Default 2-finger simulation: narrow vertical edge bars LT/RT (0.86x1.58) with analogSwipe
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.13, 0.79),
                "dpad": (0.28, 0.83),
                "right_stick": (0.69, 0.81),
                "btn_lt": (0.06, 0.43),
                "btn_lb": (0.19, 0.40),
                "btn_l3": (0.29, 0.52),
                "btn_rt": (0.94, 0.39),
                "btn_rb": (0.81, 0.38),
                "btn_r3": (0.71, 0.51),
                "btn_x": (0.83, 0.66),
                "btn_y": (0.93, 0.66),
                "btn_a": (0.83, 0.86),
                "btn_b": (0.93, 0.86),
            }),
            "scales": {
                "left_stick": 0.92, "right_stick": 0.92, "dpad": 0.88,
                "btn_lt": 0.98, "btn_rt": 0.98, "btn_lb": 0.98, "btn_rb": 0.98,
                "btn_l3": 0.90, "btn_r3": 0.90,
                "btn_a": 0.96, "btn_b": 0.96, "btn_x": 0.94, "btn_y": 0.94,
            },
            "opacities": {
                "dpad": 0.76, "btn_lt": 0.82, "btn_rt": 0.82,
                "btn_lb": 0.82, "btn_rb": 0.82, "btn_l3": 0.76, "btn_r3": 0.76,
            },
            "abxySplit": True,
            "analogSwipeTriggers": True,
            "behaviors": {
                "btn_lt": {"analogSwipe": True, "widthScale": 0.86, "heightScale": 1.58},
                "btn_rt": {"analogSwipe": True, "widthScale": 0.86, "heightScale": 1.58},
                "btn_lb": {"widthScale": 1.14, "heightScale": 0.86},
                "btn_rb": {"widthScale": 1.14, "heightScale": 0.86},
                "btn_l3": {"widthScale": 1.06, "heightScale": 0.84},
                "btn_r3": {"widthScale": 1.06, "heightScale": 0.84},
                "btn_a": {"widthScale": 1.10, "heightScale": 0.90},
                "btn_b": {"widthScale": 1.08, "heightScale": 0.90},
                "btn_x": {"widthScale": 1.04, "heightScale": 0.88},
                "btn_y": {"widthScale": 1.04, "heightScale": 0.88},
            },
        }
    if g == "SURVIVAL":
        # Default 3-finger survival/crafting (wide hotbar LB/RB + separated B/X/Y)
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.11, 0.76),
                "dpad": (0.27, 0.83),
                "right_stick": (0.68, 0.78),
                "btn_lt": (0.09, 0.16),
                "btn_lb": (0.23, 0.16),
                "btn_l3": (0.26, 0.50),
                "btn_rt": (0.91, 0.32),
                "btn_rb": (0.78, 0.31),
                "btn_r3": (0.70, 0.49),
                "btn_a": (0.91, 0.85),
                "btn_b": (0.82, 0.64),
                "btn_x": (0.93, 0.64),
                "btn_y": (0.88, 0.46),
            }),
            "scales": {
                "left_stick": 1.02, "right_stick": 1.02, "dpad": 0.84,
                "btn_lb": 1.02, "btn_rb": 1.02, "btn_lt": 1.02, "btn_rt": 1.04,
                "btn_l3": 0.84, "btn_r3": 0.84,
                "btn_a": 1.02, "btn_b": 0.96, "btn_x": 1.02, "btn_y": 0.96,
            },
            "opacities": {"dpad": 0.68, "btn_l3": 0.64, "btn_r3": 0.64},
            "abxySplit": True,
            "behaviors": {
                "btn_lb": {"widthScale": 1.18, "heightScale": 0.90},
                "btn_rb": {"widthScale": 1.18, "heightScale": 0.90},
                "btn_lt": {"widthScale": 1.20, "heightScale": 1.12},
                "btn_rt": {"widthScale": 1.18, "heightScale": 0.92},
                "btn_a": {"widthScale": 1.16, "heightScale": 0.94},
                "btn_x": {"widthScale": 1.14, "heightScale": 0.92},
                "btn_b": {"widthScale": 1.06, "heightScale": 0.90},
                "btn_y": {"widthScale": 1.06, "heightScale": 0.90},
            },
        }
    if g == "HORROR_STEALTH":
        # Default 3-finger horror/stealth (dimmed HUD for dark scenes + crisp LT/RT/B/A)
        return {
            "offsets": _positions_to_offsets({
                "left_stick": (0.11, 0.76),
                "dpad": (0.27, 0.84),
                "right_stick": (0.69, 0.78),
                "btn_lt": (0.09, 0.16),
                "btn_lb": (0.23, 0.16),
                "btn_l3": (0.26, 0.50),
                "btn_rt": (0.91, 0.32),
                "btn_rb": (0.78, 0.31),
                "btn_r3": (0.70, 0.49),
                "btn_a": (0.88, 0.86),
                "btn_b": (0.94, 0.67),
                "btn_x": (0.82, 0.55),
                "btn_y": (0.93, 0.48),
            }),
            "scales": {
                "left_stick": 1.00, "right_stick": 1.04, "dpad": 0.82,
                "btn_lt": 1.04, "btn_rt": 1.06, "btn_lb": 0.94, "btn_rb": 0.94,
                "btn_l3": 0.84, "btn_r3": 0.86,
                "btn_a": 0.98, "btn_b": 1.02, "btn_x": 0.96, "btn_y": 0.92,
            },
            "opacities": {
                "dpad": 0.55, "btn_l3": 0.55, "btn_r3": 0.55,
                "btn_lb": 0.68, "btn_rb": 0.68, "btn_view": 0.58, "btn_menu": 0.58,
            },
            "abxySplit": True,
            "behaviors": {
                "btn_lt": {"widthScale": 1.20, "heightScale": 1.12},
                "btn_rt": {"widthScale": 1.22, "heightScale": 0.92},
                "btn_lb": {"widthScale": 1.06, "heightScale": 0.88},
                "btn_rb": {"widthScale": 1.06, "heightScale": 0.88},
                "btn_a": {"widthScale": 1.12, "heightScale": 0.92},
                "btn_b": {"widthScale": 1.18, "heightScale": 0.92},
                "btn_x": {"widthScale": 1.08, "heightScale": 0.90},
                "btn_y": {"widthScale": 0.98, "heightScale": 0.88},
            },
        }
    # STANDARD (default 2-finger balanced Xbox diamond)
    return {
        "offsets": _positions_to_offsets({
            "left_stick": (0.11, 0.76),
            "dpad": (0.27, 0.82),
            "right_stick": (0.68, 0.80),
            "btn_lt": (0.08, 0.40),
            "btn_lb": (0.21, 0.40),
            "btn_l3": (0.29, 0.53),
            "btn_rt": (0.92, 0.33),
            "btn_rb": (0.79, 0.33),
            "btn_r3": (0.70, 0.49),
            "btn_y": (0.89, 0.56),
            "btn_x": (0.82, 0.71),
            "btn_b": (0.95, 0.71),
            "btn_a": (0.89, 0.86),
        }),
        "scales": {
            "left_stick": 1.00, "right_stick": 0.96, "dpad": 0.92,
            "btn_lt": 1.00, "btn_rt": 1.00, "btn_lb": 0.96, "btn_rb": 0.96,
            "btn_l3": 0.86, "btn_r3": 0.86,
        },
        "abxySplit": True,
        "behaviors": {
            "btn_lt": {"widthScale": 1.14, "heightScale": 0.92},
            "btn_rt": {"widthScale": 1.14, "heightScale": 0.92},
            "btn_lb": {"widthScale": 1.04, "heightScale": 0.90},
            "btn_rb": {"widthScale": 1.04, "heightScale": 0.90},
            "btn_l3": {"widthScale": 1.02, "heightScale": 0.84},
            "btn_r3": {"widthScale": 1.02, "heightScale": 0.84},
            "btn_a": {"widthScale": 1.10, "heightScale": 0.96},
            "btn_b": {"widthScale": 1.08, "heightScale": 0.96},
            "btn_x": {"widthScale": 1.04, "heightScale": 0.96},
            "btn_y": {"widthScale": 1.04, "heightScale": 0.96},
        },
    }


def default_scales_for_genre(genre: str) -> dict[str, float]:
    return dict(default_profile_for_genre(genre).get("scales", {}))


def detect_genre(title: str, categories: list[str] | None = None, sigl_genres: set[str] | None = None) -> str:
    combined = f"{title} {' '.join(categories or [])}".lower()
    if any(kw in combined for kw in NARRATIVE_KEYWORDS):
        return "NARRATIVE"
    if any(kw in combined for kw in RACING_KEYWORDS):
        return "RACING"
    if any(kw in combined for kw in FIGHTING_KEYWORDS):
        return "FIGHTING"
    if any(kw in combined for kw in SPORTS_KEYWORDS):
        return "SPORTS"
    if any(kw in combined for kw in HORROR_STEALTH_KEYWORDS):
        return "HORROR_STEALTH"
    if any(kw in combined for kw in PLATFORMER_KEYWORDS):
        return "PLATFORMER"
    if any(kw in combined for kw in SURVIVAL_KEYWORDS):
        return "SURVIVAL"
    if any(kw in combined for kw in STRATEGY_KEYWORDS):
        return "STRATEGY"
    if any(kw in combined for kw in SIMULATION_KEYWORDS):
        return "SIMULATION"
    if any(kw in combined for kw in FPS_KEYWORDS):
        return "FPS"
    if any(kw in combined for kw in RPG_KEYWORDS):
        return "RPG"
    if any(kw in combined for kw in ACTION_ADVENTURE_KEYWORDS):
        return "ACTION_ADVENTURE"

    sg = sigl_genres or set()
    if "FIGHTING" in sg:
        return "FIGHTING"
    if "SHOOTER" in sg:
        return "FPS"
    if "STRATEGY" in sg:
        return "STRATEGY"
    if "SIMULATION" in sg:
        return "SIMULATION"
    if "RPG" in sg:
        return "RPG"
    return "STANDARD"


def _parse_offset_pair(raw_val: Any) -> tuple[float, float] | None:
    if isinstance(raw_val, list) and len(raw_val) >= 2:
        rx, ry = raw_val[0], raw_val[1]
    elif isinstance(raw_val, dict):
        rx, ry = raw_val.get("x"), raw_val.get("y")
    else:
        return None
    if isinstance(rx, bool) or isinstance(ry, bool):
        return None
    try:
        fx, fy = float(rx), float(ry)
    except (TypeError, ValueError):
        return None
    if not (math.isfinite(fx) and math.isfinite(fy)):
        return None
    return max(-MAX_OFFSET_RATIO, min(MAX_OFFSET_RATIO, fx)), max(-MAX_OFFSET_RATIO, min(MAX_OFFSET_RATIO, fy))


def _sanitize_offsets_map(
    raw_map: Any,
    active_custom_ids: set[str],
    inline_offsets: dict[str, tuple[float, float]] | None = None,
) -> dict[str, list[float]]:
    candidates: dict[str, tuple[float, float]] = {}
    if inline_offsets:
        candidates.update(inline_offsets)
    if isinstance(raw_map, dict):
        for node_id, raw_val in raw_map.items():
            if len(candidates) >= MAX_NODES_PER_PROFILE:
                break
            if node_id not in STANDARD_NODE_IDS and node_id not in active_custom_ids:
                continue
            pair = _parse_offset_pair(raw_val)
            if pair is not None:
                candidates[node_id] = pair

    safe: dict[str, list[float]] = {}
    placed_major: list[tuple[str, float, float]] = []
    for node_id, (dx, dy) in candidates.items():
        anchor = DEFAULT_NODE_ANCHORS.get(node_id)
        if anchor is None:
            continue
        tx = max(0.04, min(0.96, anchor[0] + dx))
        ty = max(0.04, min(0.96, anchor[1] + dy))
        ndx = round(tx - anchor[0], 3)
        ndy = round(ty - anchor[1], 3)
        if node_id in MAJOR_OVERLAP_CHECK_NODES:
            collides = any(math.hypot(tx - px, ty - py) < MIN_MAJOR_NODE_DISTANCE for _, px, py in placed_major)
            if collides:
                continue
            placed_major.append((node_id, tx, ty))
        if abs(ndx) >= 0.004 or abs(ndy) >= 0.004:
            safe[node_id] = [ndx, ndy]
    return safe


def _sanitize_behaviors_map(raw_map: Any, active_custom_ids: set[str]) -> dict[str, dict[str, Any]]:
    if not isinstance(raw_map, dict):
        return {}
    out: dict[str, dict[str, Any]] = {}
    for node_id, entry in raw_map.items():
        if len(out) >= MAX_NODES_PER_PROFILE:
            break
        if node_id not in STANDARD_NODE_IDS and node_id not in active_custom_ids:
            continue
        if not isinstance(entry, dict):
            continue
        clean: dict[str, Any] = {}
        raw_mode = str(entry.get("pressMode") or entry.get("mode") or "").strip().upper()
        if raw_mode in {"TOGGLE", "TOGGLE_HOLD", "HOLD"}:
            clean["pressMode"] = "TOGGLE_HOLD"
        elif raw_mode == "TURBO":
            clean["pressMode"] = "TURBO"
        if "turboHz" in entry and not isinstance(entry["turboHz"], bool):
            try:
                hz = int(entry["turboHz"])
                hz = max(5, min(20, hz))
                if hz != 10:
                    clean["turboHz"] = hz
            except (TypeError, ValueError):
                pass
        if isinstance(entry.get("analogSwipe"), bool):
            clean["analogSwipe"] = entry["analogSwipe"]
        for dim_key in ("widthScale", "heightScale"):
            if dim_key in entry and not isinstance(entry[dim_key], bool):
                try:
                    val = float(entry[dim_key])
                    if math.isfinite(val):
                        clamped = round(max(0.60, min(1.80, val)), 2)
                        if abs(clamped - 1.0) >= 0.03:
                            clean[dim_key] = clamped
                except (TypeError, ValueError):
                    pass
        if clean:
            out[node_id] = clean
    return out


def sanitize_profile(raw: dict[str, Any]) -> dict[str, Any] | None:
    """Strictly validates and clamps a v2 profile to Ravno's safe runtime limits."""
    if not isinstance(raw, dict):
        return None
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

    genre = normalize_genre_code(raw.get("genre"))

    base_preset = str(raw.get("basePreset") or "").strip().upper()
    if base_preset not in VALID_PRESETS:
        base_preset = preset_for_genre(genre)

    abxy_split = bool(raw.get("abxySplit", False))
    dpad_split = bool(raw.get("dpadSplit", False))

    custom_buttons: list[dict[str, Any]] = []
    used_custom_ids: set[str] = set()
    inline_custom_offsets: dict[str, tuple[float, float]] = {}
    inline_custom_scales: dict[str, float] = {}
    raw_custom = raw.get("customButtons")
    if isinstance(raw_custom, list):
        seen_combos: set[tuple[int, ...]] = set()
        for entry in raw_custom:
            if not isinstance(entry, dict) or len(custom_buttons) >= MAX_CUSTOM_BUTTONS:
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
            requested_id = str(entry.get("id") or "").strip()
            if requested_id in CUSTOM_NODE_IDS and requested_id not in used_custom_ids:
                custom_id = requested_id
            else:
                custom_id = next(
                    (f"custom_{idx}" for idx in range(1, MAX_CUSTOM_BUTTONS + 1) if f"custom_{idx}" not in used_custom_ids),
                    f"custom_{len(custom_buttons) + 1}",
                )
            used_custom_ids.add(custom_id)
            btn_obj: dict[str, Any] = {
                "isRound": bool(entry.get("isRound", True)),
                "buttons": clean_btns,
            }
            if requested_id in CUSTOM_NODE_IDS:
                btn_obj["id"] = custom_id
            custom_buttons.append(btn_obj)
            inline_off = _parse_offset_pair(entry.get("offset"))
            if inline_off is not None:
                inline_custom_offsets[custom_id] = inline_off
            if "scale" in entry and not isinstance(entry["scale"], bool):
                try:
                    sc = float(entry["scale"])
                    if math.isfinite(sc):
                        inline_custom_scales[custom_id] = round(max(MIN_SCALE, min(MAX_SCALE, sc)), 2)
                except (TypeError, ValueError):
                    pass

    active_custom_ids = set(used_custom_ids)

    scales: dict[str, float] = {}
    for cid, sc in inline_custom_scales.items():
        if abs(sc - 1.0) >= 0.03:
            scales[cid] = sc
    raw_scales = raw.get("scales")
    if isinstance(raw_scales, dict):
        for node_id, val in raw_scales.items():
            if len(scales) >= MAX_NODES_PER_PROFILE:
                break
            if node_id not in STANDARD_NODE_IDS and node_id not in active_custom_ids:
                continue
            if isinstance(val, bool):
                continue
            try:
                num = float(val)
            except (TypeError, ValueError):
                continue
            if not math.isfinite(num):
                continue
            clamped = round(max(MIN_SCALE, min(MAX_SCALE, num)), 2)
            if abs(clamped - 1.0) >= 0.03:
                scales[node_id] = clamped

    opacities: dict[str, float] = {}
    raw_opacities = raw.get("opacities")
    if isinstance(raw_opacities, dict):
        for node_id, val in raw_opacities.items():
            if len(opacities) >= MAX_NODES_PER_PROFILE:
                break
            if node_id not in STANDARD_NODE_IDS and node_id not in active_custom_ids:
                continue
            if isinstance(val, bool):
                continue
            try:
                num = float(val)
            except (TypeError, ValueError):
                continue
            if not math.isfinite(num):
                continue
            clamped = round(max(MIN_OPACITY, min(MAX_OPACITY, num)), 2)
            if clamped < 0.99:
                opacities[node_id] = clamped

    offsets = _sanitize_offsets_map(raw.get("offsets"), active_custom_ids, inline_custom_offsets)
    portrait_offsets = _sanitize_offsets_map(raw.get("portraitOffsets"), active_custom_ids)
    behaviors = _sanitize_behaviors_map(raw.get("behaviors"), active_custom_ids)

    hidden_buttons: list[str] = []
    raw_hidden = raw.get("hiddenButtons")
    if isinstance(raw_hidden, list):
        for item in raw_hidden:
            node_id = str(item or "").strip()
            protected_core = node_id in CORE_PLAY_PROTECTED_NODES and not (node_id == "abxy" and abxy_split)
            if (
                node_id in STANDARD_NODE_IDS
                and node_id not in SYSTEM_PROTECTED_NODES
                and not protected_core
                and node_id not in hidden_buttons
                and len(hidden_buttons) < MAX_HIDDEN_BUTTONS
            ):
                hidden_buttons.append(node_id)

    toggle_buttons: list[str] = []
    raw_toggles = raw.get("toggleButtons")
    if isinstance(raw_toggles, list):
        for item in raw_toggles:
            node_id = str(item or "").strip()
            if (
                node_id in TOGGLE_ELIGIBLE_NODES
                and (node_id in STANDARD_NODE_IDS or node_id in active_custom_ids)
                and node_id not in toggle_buttons
                and len(toggle_buttons) < 4
            ):
                toggle_buttons.append(node_id)

    author = str(raw.get("author") or "").strip()[:48]
    analog_swipe = raw.get("analogSwipeTriggers")
    if not isinstance(analog_swipe, bool):
        analog_swipe = True if genre in {"RACING", "SIMULATION"} else None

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
    if offsets:
        result["offsets"] = offsets
    if portrait_offsets:
        result["portraitOffsets"] = portrait_offsets
    if scales:
        result["scales"] = scales
    if opacities:
        result["opacities"] = opacities
    if hidden_buttons:
        result["hiddenButtons"] = hidden_buttons
    if behaviors:
        result["behaviors"] = behaviors
    if toggle_buttons:
        result["toggleButtons"] = toggle_buttons
    if analog_swipe is not None:
        result["analogSwipeTriggers"] = analog_swipe
    if abxy_split:
        result["abxySplit"] = True
    if dpad_split:
        result["dpadSplit"] = True
    if custom_buttons:
        result["customButtons"] = custom_buttons
    return result


def merge_with_genre_baseline(profile_data: dict[str, Any], genre: str) -> dict[str, Any]:
    """Merges a v2 genre baseline underneath profile-specific overrides so every game has rich v2 positioning."""
    base = default_profile_for_genre(genre)
    if not base:
        return dict(profile_data)
    merged: dict[str, Any] = dict(profile_data)
    merged["offsets"] = {**base.get("offsets", {}), **(profile_data.get("offsets") or {})}
    merged["portraitOffsets"] = {**base.get("portraitOffsets", {}), **(profile_data.get("portraitOffsets") or {})}
    merged["scales"] = {**base.get("scales", {}), **(profile_data.get("scales") or {})}
    merged["opacities"] = {**base.get("opacities", {}), **(profile_data.get("opacities") or {})}
    merged["behaviors"] = {**base.get("behaviors", {}), **(profile_data.get("behaviors") or {})}
    if not merged.get("hiddenButtons") and base.get("hiddenButtons"):
        merged["hiddenButtons"] = list(base["hiddenButtons"])
    if not merged.get("toggleButtons") and base.get("toggleButtons"):
        merged["toggleButtons"] = list(base["toggleButtons"])
    if not merged.get("customButtons") and base.get("customButtons"):
        merged["customButtons"] = list(base["customButtons"])
    if "abxySplit" not in merged and base.get("abxySplit"):
        merged["abxySplit"] = True
    if "dpadSplit" not in merged and base.get("dpadSplit"):
        merged["dpadSplit"] = True
    if merged.get("analogSwipeTriggers") is None and base.get("analogSwipeTriggers") is not None:
        merged["analogSwipeTriggers"] = base["analogSwipeTriggers"]
    return merged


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
    genre_base = default_profile_for_genre(genre)

    # Never hide default Xbox buttons in auto/community layouts (unused controls are dimmed/compact instead)
    hidden: list[str] = []

    keys = [normalize_key(filename_stem), slugify_hyphen(filename_stem)]
    if title:
        keys.append(normalize_key(title))
    if product_id:
        keys.append(product_id.lower())

    merged_tak = merge_with_genre_baseline({
        "productId": product_id,
        "title": title,
        "keys": keys,
        "source": "community_better_xcloud",
        "author": author,
        "genre": genre,
        "basePreset": base_preset,
        "scales": dict(genre_base.get("scales", {})),
        "hiddenButtons": hidden,
        "toggleButtons": toggle_nodes[:4],
        "analogSwipeTriggers": True if (has_analog_pull or genre in {"RACING", "SIMULATION"}) else None,
        "customButtons": combo_buttons[:MAX_CUSTOM_BUTTONS],
    }, genre)
    return sanitize_profile(merged_tak)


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
        "You optimize virtual touchscreen Xbox gamepad layouts (schemaVersion 2) for mobile players on Xbox Cloud Gaming.\n"
        "For each game in the JSON array below, return a JSON object with a single key \"games\" containing "
        "an array of layout profiles (one per input game, matching productId).\n\n"
        "Strict rules:\n"
        "- genre MUST be one of: FPS, ACTION_ADVENTURE, NARRATIVE, RACING, FIGHTING, SPORTS, RPG, STRATEGY, SIMULATION, PLATFORMER, SURVIVAL, HORROR_STEALTH, STANDARD\n"
        "- basePreset MUST be one of: STANDARD, FPS_PRO, RACING, FIGHTING, SPORTS, COMPACT\n"
        "- offsets: object mapping node IDs to [dx, dy] screen-ratio deltas in [-0.75, 0.75] so controls sit ergonomically "
        "(e.g. pull LT/RT down toward thumbs for FPS/Racing, shift right_stick inward for aiming).\n"
        "- scales: object mapping keys from [btn_lt, btn_lb, btn_l3, btn_r3, btn_rb, btn_rt, "
        "left_stick, right_stick, dpad, abxy, btn_a, btn_b, btn_x, btn_y, custom_1, custom_2, custom_3, custom_4] to numbers between 0.50 and 1.80.\n"
        "- opacities: optional object mapping secondary nodes to opacity in [0.40, 0.90].\n"
        "- behaviors: optional object mapping nodeId -> {\"pressMode\": \"NORMAL\"|\"TOGGLE_HOLD\"|\"TURBO\", "
        "\"analogSwipe\": bool, \"widthScale\": 0.7..1.5, \"heightScale\": 0.7..1.6}.\n"
        "- abxySplit: true (split A/B/X/Y for ergonomic thumb placement).\n"
        "- hiddenButtons: MUST be empty [] (NEVER hide any default Xbox button; lower opacity/scale instead).\n"
        "- customButtons: optional array (max 2) of helpful 2-button combo shortcuts using Xbox button indices "
        "(0=A, 1=B, 2=X, 3=Y, 4=LB, 5=RB, 6=LT, 7=RT, 10=L3, 11=R3), format {\"id\": \"custom_3\", \"isRound\": false, \"buttons\": [0, 2]}.\n"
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
            ai_genre = str(merged.get("genre") or "").strip().upper()
            if ai_genre not in VALID_GENRES:
                ai_genre = detect_genre(
                    src_game["title"],
                    src_game.get("categories"),
                    set(src_game.get("siglGenres", [])),
                )
            merged["genre"] = ai_genre
            clean = sanitize_profile(merge_with_genre_baseline(merged, ai_genre))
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
    prev_schema = int(data.get("schemaVersion", 1)) if isinstance(data, dict) else 1
    games = data.get("games") if isinstance(data, dict) else None
    if not isinstance(games, list):
        return {}
    existing: dict[str, dict[str, Any]] = {}
    for entry in games:
        if not isinstance(entry, dict):
            continue
        raw_genre = str(entry.get("genre") or "STANDARD").strip().upper()
        # Upgrade legacy v1 entries that lack offsets/behaviors/opacities with rich v2 genre baseline
        if prev_schema < SCHEMA_VERSION and not entry.get("offsets") and raw_genre != "STANDARD":
            entry = merge_with_genre_baseline(entry, raw_genre)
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
    # 1. Verify key normalization and genre alias normalization
    assert normalize_key("Forza Horizon 5!") == "forza_horizon_5"
    assert normalize_key("Xbox Cloud Game") == ""
    assert len(VALID_GENRES) == 13
    assert normalize_genre_code("RPG_STRATEGY") == "RPG"
    assert detect_genre("Hollow Knight") == "PLATFORMER"
    assert detect_genre("Microsoft Flight Simulator") == "SIMULATION"
    assert detect_genre("Tell Me Why") == "NARRATIVE"
    assert detect_genre("Resident Evil 2") == "HORROR_STEALTH"
    assert detect_genre("Minecraft") == "SURVIVAL"
    assert detect_genre("Age of Empires IV") == "STRATEGY"

    # 2. Verify all 13 v2 genre baselines have complete offsets, scales, abxySplit, zero hidden buttons, no portraitOffsets
    for g in sorted(VALID_GENRES):
        prof = sanitize_profile({
            "title": f"Sample {g}",
            "source": "genre_auto",
            "genre": g,
            "basePreset": preset_for_genre(g),
            **default_profile_for_genre(g),
        })
        assert prof is not None, f"Failed sanitizing {g}"
        assert prof.get("genre") == g, f"Genre mismatch for {g}: {prof.get('genre')}"
        assert prof.get("offsets"), f"{g} missing offsets"
        assert prof.get("scales"), f"{g} missing scales"
        assert prof.get("abxySplit") is True, f"{g} must split ABXY"
        assert not prof.get("hiddenButtons"), f"{g} must not hide any default Xbox button"
        assert not prof.get("portraitOffsets"), f"{g} must leave portraitOffsets empty"
        if g == "RACING":
            assert prof["scales"]["right_stick"] < 0.80
            assert prof.get("analogSwipeTriggers") is True
            assert prof["behaviors"]["btn_rt"]["heightScale"] >= 1.48
        if g == "SIMULATION":
            assert prof.get("analogSwipeTriggers") is True
            assert prof["behaviors"]["btn_lt"]["widthScale"] < 1.0
            assert prof["behaviors"]["btn_lt"]["heightScale"] >= 1.50
            assert prof["behaviors"]["btn_rt"]["heightScale"] >= 1.50
        if g == "FIGHTING":
            cbs = prof.get("customButtons", [])
            assert [c.get("id") for c in cbs] == ["custom_3", "custom_4"], f"Unexpected Fighting customButtons: {cbs}"
            assert cbs[0]["buttons"] == [0, 2]
            assert cbs[1]["buttons"] == [1, 3]
            assert "custom_3" in prof["offsets"] and "custom_4" in prof["offsets"]
        if g == "SPORTS":
            assert "btn_rt" in prof.get("toggleButtons", [])
            assert prof["behaviors"]["btn_rt"]["pressMode"] == "TOGGLE_HOLD"

    # 3. Verify TAK conversion (combo buttons + toggle + v2 offsets + no hidden buttons)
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
    assert parsed.get("offsets"), "TAK profile should inherit v2 offsets"
    assert "btn_lb" in parsed.get("toggleButtons", [])
    assert parsed.get("customButtons") == [{"isRound": True, "buttons": [4, 5]}]
    assert not parsed.get("hiddenButtons"), "TAK profile must not hide default Xbox buttons"

    # 4. Verify strict v2 sanitizer clamps scales (0.50..1.80), opacities, drops essential hides,
    #    prevents colliding major offsets, and caps customButtons at 4
    dirty = {
        "productId": "BT5P2X999VH2",
        "title": "Fortnite",
        "source": "ai_github",
        "genre": "FPS",
        "basePreset": "FPS_PRO",
        "scales": {"btn_rt": 9.99, "btn_lt": 0.10, "evil_node": 1.2, "btn_a": 1.0},
        "opacities": {"dpad": 0.05, "btn_view": 2.0, "fake": 0.5},
        "offsets": {
            "btn_lt": [0.02, 0.30],
            "left_stick": [-0.01, -0.39],  # collides right on top of btn_lt -> must be dropped
            "bad_node": [0.1, 0.1],
        },
        "hiddenButtons": ["btn_menu", "btn_view", "btn_xbox", "left_stick", "abxy", "btn_r3", "fake"],
        "toggleButtons": ["btn_l3", "btn_xbox", "left_stick"],
        "behaviors": {
            "btn_rt": {"pressMode": "TURBO", "turboHz": 99, "widthScale": 5.0},
        },
        "customButtons": [
            {"isRound": True, "buttons": [0, 99, -5, 4]},
            {"isRound": False, "buttons": [99]},
            {"isRound": False, "buttons": [4, 5]},
            {"isRound": True, "buttons": [2, 3]},
            {"isRound": True, "buttons": [1, 2]},
            {"isRound": True, "buttons": [0, 3]},  # 5th valid -> capped at 4
        ],
    }
    clean = sanitize_profile(dirty)
    assert clean is not None
    assert clean["scales"] == {"btn_rt": 1.8, "btn_lt": 0.5}
    assert clean["opacities"] == {"dpad": 0.25}
    assert "btn_lt" in clean["offsets"] and "left_stick" not in clean["offsets"]
    assert clean["hiddenButtons"] == ["btn_r3"]
    assert clean["toggleButtons"] == ["btn_l3"]
    assert clean["behaviors"]["btn_rt"] == {"pressMode": "TURBO", "turboHz": 20, "widthScale": 1.8}
    assert len(clean["customButtons"]) == 4

    print("Self-test PASSED: 13 schema v2 genre profiles, TAK parser, overlap & strict sanitizer verified.")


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

    # 4. Ensure remaining popular Xbox Cloud games at least have rich v2 genre profiles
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
            **default_profile_for_genre(genre),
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
        "schemaVersion": SCHEMA_VERSION,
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

    serialized = json.dumps(output_doc, ensure_ascii=False, indent=2) + "\n"
    if len(serialized.encode("utf-8")) > MAX_JSON_BYTES:
        serialized = json.dumps(output_doc, ensure_ascii=False, separators=(",", ":")) + "\n"
    if len(serialized.encode("utf-8")) > MAX_JSON_BYTES:
        print(f"ERROR: Output exceeds MAX_JSON_BYTES ({MAX_JSON_BYTES}).", file=sys.stderr)
        return 1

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
        f.write(serialized)

    print(
        f"Wrote {args.output}: schemaVersion={SCHEMA_VERSION}, total={len(final_games)} "
        f"(community={count_community}, ai={count_ai}, genre_auto={count_genre})."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
