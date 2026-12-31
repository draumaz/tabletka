#!/usr/bin/env python3
"""
Clean-room offline substance catalog builder for Tabletka.

Ingests ONLY open-licensed public datasets from the reference data/sources/ directory:
  - psychonautwiki.json         (CC BY-SA 4.0)
  - tripsit.json                (Open reference factsheets)
  - open-pharma-catalog.json    (FDA GSRS / openFDA — US Public Domain / CC0)
  - pubchem-properties.json     (NCBI PubChem — US Public Domain)
  - pubchem-cids.json           (NCBI PubChem — US Public Domain)
  - dailymed-labels.json        (NLM DailyMed — US Public Domain)
  - combination-products.json   (Open pharmacopoeia combo mappings)
  - localized-names-wikidata.json (Wikidata — CC0 1.0)
  - wikipedia-popularity.json   (Wikipedia pageview scores — CC0 / CC BY-SA)

Plus newly authored clean-room published reference tables in tools/reference_data/.

Explicitly EXCLUDES nervewing.json, dosewiki*.json, drug-community*.json,
piru data/curated/, and piru data/enrichment/.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sqlite3
import sys
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[1]
REF_DATA = ROOT / "tools" / "reference_data"
DEFAULT_SOURCES = Path("/home/emma/android-repos/piru/data/sources")
OUT_DB = ROOT / "app" / "src" / "main" / "assets" / "tabletka_catalog.db"
OUT_LICENSES = ROOT / "app" / "src" / "main" / "assets" / "DATA-LICENSES.txt"

SCHEMA_VERSION = 1

CATEGORY_MAP = {
    "stimulant": "Stimulant",
    "stimulants": "Stimulant",
    "psychedelic": "Psychedelic",
    "psychedelics": "Psychedelic",
    "empathogen": "Empathogen",
    "entactogen": "Empathogen",
    "dissociative": "Dissociative",
    "dissociatives": "Dissociative",
    "depressant": "Depressant",
    "depressants": "Depressant",
    "sedative": "Depressant",
    "benzodiazepine": "Benzodiazepine",
    "benzodiazepines": "Benzodiazepine",
    "benzo": "Benzodiazepine",
    "barbiturate": "Barbiturate",
    "opioid": "Opioid",
    "opioids": "Opioid",
    "opiate": "Opioid",
    "cannabinoid": "Cannabinoid",
    "cannabinoids": "Cannabinoid",
    "deliriant": "Deliriant",
    "nootropic": "Nootropic",
    "eugeroic": "Eugeroic",
    "gabapentinoid": "Gabapentinoid",
    "ssri": "SSRI",
    "snri": "SNRI",
    "tca": "TCA",
    "maoi": "MAOI",
    "antidepressant": "Antidepressant",
    "antipsychotic": "Antipsychotic",
    "antihistamine": "Antihistamine",
    "analgesic": "Analgesic",
    "supplement": "Supplement",
    "vitamin": "Vitamin",
    "mineral": "Mineral",
    "moodstabilizer": "MoodStabilizer",
    "cardiovascular": "Cardiovascular",
    "orexinantagonist": "OrexinAntagonist",
    "research-chemical": "ResearchChemical",
    "research chemical": "ResearchChemical",
    "common": "Other",
    "habit-forming": "Other",
    "tentative": "Other",
}

ROUTE_MAP = {
    "oral": "oral",
    "po": "oral",
    "ingested": "oral",
    "sublingual": "sublingual",
    "buccal": "buccal",
    "insufflated": "insufflation",
    "insufflation": "insufflation",
    "intranasal": "insufflation",
    "snorted": "insufflation",
    "inhaled": "inhalation",
    "inhalation": "inhalation",
    "smoked": "inhalation",
    "vaporized": "inhalation",
    "vaped": "inhalation",
    "iv": "intravenous",
    "intravenous": "intravenous",
    "im": "intramuscular",
    "intramuscular": "intramuscular",
    "sc": "subcutaneous",
    "subcutaneous": "subcutaneous",
    "transdermal": "transdermal",
    "topical": "topical",
    "rectal": "rectal",
    "plugged": "rectal",
    "boofed": "rectal",
}

ISO_ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"


def norm_key(name: str) -> str:
    return re.sub(r"\s+", " ", name.strip().lower())


def slugify(name: str) -> str:
    s = re.sub(r"[^a-z0-9]+", "-", name.strip().lower()).strip("-")
    return s or "substance"


def normalize_route(raw: str | None) -> str:
    if not raw:
        return "oral"
    return ROUTE_MAP.get(raw.strip().lower(), "other")


def normalize_category(raw: str | list[str] | None) -> str:
    if isinstance(raw, list):
        for item in raw:
            c = normalize_category(item)
            if c != "Other":
                return c
        return "Other"
    if not raw:
        return "Other"
    key = raw.strip().lower()
    if key in CATEGORY_MAP:
        return CATEGORY_MAP[key]
    for token, cat in CATEGORY_MAP.items():
        if token in key and cat != "Other":
            return cat
    return "Other"


def iso7064_check(payload: str) -> str:
    p = 36
    for ch in payload:
        v = ISO_ALPHABET.find(ch)
        if v < 0:
            v = 0
        p = (p + v) % 36
        if p == 0:
            p = 36
        p = (2 * p) % 37
    return ISO_ALPHABET[(37 - p) % 36]


def make_psid(name: str, inchikey: str | None = None) -> str:
    if inchikey and len(inchikey) >= 14 and re.fullmatch(r"[A-Z]{14}", inchikey[:14]):
        family = inchikey[:14]
    else:
        digest = hashlib.sha256(norm_key(name).encode("utf-8")).digest()
        first_digit = str(digest[0] % 10)
        letters = "".join(chr(ord("A") + (b % 26)) for b in digest[1:14])
        family = first_digit + letters
    payload = f"P1{family}000"
    chk = iso7064_check(payload)
    return f"P1-{family}-0-0-0-{chk}"


def parse_number_unit(text: str) -> tuple[float | None, str | None]:
    if not text:
        return None, None
    m = re.search(r"(\d+(?:\.\d+)?)\s*(µg|μg|mcg|ug|mg|g|ml|mL|ug/h|drops|puffs|tabs|caps|iu)?", text, re.I)
    if not m:
        return None, None
    val = float(m.group(1))
    unit = (m.group(2) or "mg").replace("ug", "µg").replace("mcg", "µg").replace("μg", "µg")
    if unit.lower() == "ml":
        unit = "mL"
    return val, unit


def parse_range_str(text: str) -> tuple[float | None, float | None, str | None]:
    if not text or not isinstance(text, str):
        return None, None, None
    m = re.search(r"(\d+(?:\.\d+)?)\s*[-–—~to]+\s*(\d+(?:\.\d+)?)\s*(µg|μg|mcg|ug|mg|g|ml|mL|min|minutes|hr|hrs|hour|hours|h)?", text, re.I)
    if m:
        u = (m.group(3) or "").lower()
        return float(m.group(1)), float(m.group(2)), u
    m2 = re.search(r"(\d+(?:\.\d+)?)\s*(µg|μg|mcg|ug|mg|g|ml|mL|min|minutes|hr|hrs|hour|hours|h)?", text, re.I)
    if m2:
        v = float(m2.group(1))
        return v, v, (m2.group(2) or "").lower()
    return None, None, None


def to_minutes(val: float | None, unit_hint: str | None, default_unit: str = "hours") -> float | None:
    if val is None:
        return None
    u = (unit_hint or default_unit).lower()
    if u.startswith("min") or u == "m":
        return val
    if u.startswith("d"):
        return val * 1440.0
    if u.startswith("s"):
        return val / 60.0
    return val * 60.0


def load_json(path: Path) -> Any:
    with open(path, "r", encoding="utf-8") as f:
        return json.load(f)


def init_schema(conn: sqlite3.Connection) -> None:
    conn.executescript(
        """
        PRAGMA journal_mode = OFF;
        PRAGMA synchronous = OFF;

        CREATE TABLE meta (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        );

        CREATE TABLE sources (
            slug TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            license TEXT NOT NULL,
            url TEXT,
            default_priority INTEGER NOT NULL
        );

        CREATE TABLE substances (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            slug TEXT NOT NULL UNIQUE,
            canonical_name TEXT NOT NULL,
            norm_name TEXT NOT NULL UNIQUE,
            psid TEXT NOT NULL,
            category TEXT NOT NULL,
            medical_category TEXT,
            display_class TEXT NOT NULL,
            regulatory_status TEXT,
            is_approved_medicine INTEGER NOT NULL DEFAULT 0,
            who_essential INTEGER NOT NULL DEFAULT 0,
            atc_primary TEXT,
            default_route TEXT NOT NULL DEFAULT 'oral',
            summary TEXT,
            popularity REAL NOT NULL DEFAULT 0,
            pubchem_cid INTEGER,
            cas TEXT,
            unii TEXT,
            inchikey TEXT,
            smiles TEXT,
            formula TEXT,
            molecular_weight REAL,
            xlogp REAL,
            tpsa REAL,
            hbd INTEGER,
            hba INTEGER,
            iupac TEXT,
            source_slug TEXT NOT NULL,
            source_url TEXT
        );

        CREATE TABLE aliases (
            substance_id INTEGER NOT NULL,
            alias TEXT NOT NULL,
            norm_alias TEXT NOT NULL,
            lang TEXT,
            kind TEXT NOT NULL DEFAULT 'synonym',
            PRIMARY KEY (substance_id, norm_alias)
        );

        CREATE TABLE dose_ranges (
            substance_id INTEGER NOT NULL,
            route TEXT NOT NULL,
            source_slug TEXT NOT NULL,
            unit TEXT NOT NULL,
            threshold REAL,
            light_min REAL,
            light_max REAL,
            common_min REAL,
            common_max REAL,
            strong_min REAL,
            strong_max REAL,
            heavy REAL,
            note TEXT,
            PRIMARY KEY (substance_id, route, source_slug)
        );

        CREATE TABLE durations (
            substance_id INTEGER NOT NULL,
            route TEXT NOT NULL,
            source_slug TEXT NOT NULL,
            onset_min REAL, onset_max REAL,
            comeup_min REAL, comeup_max REAL,
            peak_min REAL, peak_max REAL,
            offset_min REAL, offset_max REAL,
            afterglow_min REAL, afterglow_max REAL,
            total_min REAL, total_max REAL,
            PRIMARY KEY (substance_id, route, source_slug)
        );

        CREATE TABLE half_lives (
            substance_id INTEGER PRIMARY KEY,
            hl_minutes REAL,
            hl_min REAL,
            hl_max REAL,
            source_slug TEXT NOT NULL
        );

        CREATE TABLE pk_routes (
            substance_id INTEGER NOT NULL,
            route TEXT NOT NULL,
            tmax_minutes REAL,
            bioavailability REAL,
            vd_l_kg REAL,
            fu REAL,
            food_delay_minutes REAL,
            is_zero_order INTEGER NOT NULL DEFAULT 0,
            vmax_mg_min_ref REAL,
            weight_ref_kg REAL,
            source_slug TEXT NOT NULL,
            PRIMARY KEY (substance_id, route)
        );

        CREATE TABLE bindings (
            substance_id INTEGER NOT NULL,
            target TEXT NOT NULL,
            kind TEXT NOT NULL,
            value_nm REAL NOT NULL,
            action TEXT,
            source_slug TEXT NOT NULL
        );

        CREATE TABLE cyp_roles (
            norm_name TEXT NOT NULL,
            pathway TEXT NOT NULL,
            role TEXT NOT NULL,
            strength TEXT NOT NULL,
            fm REAL,
            is_prodrug_activation INTEGER NOT NULL DEFAULT 0,
            kinetics TEXT,
            washout_hours REAL,
            note TEXT
        );

        CREATE TABLE active_metabolites (
            substance_id INTEGER NOT NULL,
            metabolite_name TEXT NOT NULL,
            formation_pct REAL NOT NULL,
            potency_pct REAL NOT NULL,
            hl_minutes REAL,
            mechanism_vs_parent TEXT NOT NULL
        );

        CREATE TABLE interaction_rules (
            class_a TEXT NOT NULL,
            class_b TEXT NOT NULL,
            severity TEXT NOT NULL,
            summary TEXT NOT NULL,
            escalate TEXT,
            PRIMARY KEY (class_a, class_b)
        );

        CREATE TABLE pair_overrides (
            norm_a TEXT NOT NULL,
            norm_b TEXT NOT NULL,
            verdict TEXT NOT NULL,
            summary TEXT NOT NULL,
            metabolite TEXT,
            PRIMARY KEY (norm_a, norm_b)
        );

        CREATE TABLE substance_interaction_classes (
            norm_name TEXT NOT NULL,
            drug_class TEXT NOT NULL,
            PRIMARY KEY (norm_name, drug_class)
        );

        CREATE TABLE category_interaction_classes (
            category TEXT NOT NULL,
            drug_class TEXT NOT NULL,
            PRIMARY KEY (category, drug_class)
        );

        CREATE TABLE combination_products (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            slug TEXT NOT NULL UNIQUE,
            canonical_name TEXT NOT NULL,
            display_name TEXT NOT NULL,
            unit_word TEXT NOT NULL,
            default_route TEXT NOT NULL,
            regulatory_status TEXT,
            aliases_json TEXT
        );

        CREATE TABLE combination_components (
            combo_id INTEGER NOT NULL,
            position INTEGER NOT NULL,
            substance_name TEXT NOT NULL,
            amount_per_unit REAL,
            unit TEXT NOT NULL,
            route TEXT NOT NULL
        );

        CREATE TABLE ester_pk (
            id TEXT PRIMARY KEY,
            analyte TEXT NOT NULL,
            name TEXT NOT NULL,
            route TEXT NOT NULL,
            canonical_unit TEXT NOT NULL,
            alt_unit TEXT NOT NULL,
            alt_factor REAL NOT NULL,
            d REAL NOT NULL,
            k1 REAL NOT NULL,
            k2 REAL NOT NULL,
            k3 REAL NOT NULL,
            typical_interval_days INTEGER NOT NULL,
            source TEXT NOT NULL
        );

        CREATE TABLE product_release (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            product TEXT NOT NULL,
            substance TEXT NOT NULL,
            release_form TEXT NOT NULL,
            half_life_minutes REAL NOT NULL,
            inputs_json TEXT NOT NULL,
            note TEXT
        );

        CREATE TABLE benzo_equivalents (
            name TEXT PRIMARY KEY,
            norm_name TEXT NOT NULL,
            equiv_dose_mg REAL NOT NULL,
            range_text TEXT,
            half_life_hours TEXT,
            active_metabolites TEXT,
            cited INTEGER NOT NULL DEFAULT 1,
            source TEXT NOT NULL
        );

        CREATE TABLE opioid_mme (
            name TEXT PRIMARY KEY,
            norm_name TEXT NOT NULL,
            mme_per_mg REAL,
            convertibility TEXT NOT NULL,
            note TEXT NOT NULL
        );

        CREATE TABLE drug_classes (
            slug TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            mechanism TEXT NOT NULL,
            pk_summary TEXT NOT NULL,
            cautions TEXT NOT NULL,
            recovery TEXT NOT NULL
        );

        CREATE TABLE effect_glossary (
            id TEXT PRIMARY KEY,
            domain TEXT NOT NULL,
            name TEXT NOT NULL,
            summary TEXT NOT NULL
        );

        CREATE TABLE substance_effects (
            substance_id INTEGER NOT NULL,
            effect TEXT NOT NULL,
            source_slug TEXT NOT NULL,
            PRIMARY KEY (substance_id, effect, source_slug)
        );

        CREATE TABLE drink_presets (
            id TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            abv REAL NOT NULL,
            volume_ml REAL NOT NULL,
            substance TEXT NOT NULL
        );

        CREATE INDEX idx_substances_norm ON substances(norm_name);
        CREATE INDEX idx_substances_cat ON substances(category);
        CREATE INDEX idx_substances_med ON substances(is_approved_medicine);
        CREATE INDEX idx_aliases_norm ON aliases(norm_alias);
        CREATE INDEX idx_aliases_sub ON aliases(substance_id);
        CREATE INDEX idx_dose_sub ON dose_ranges(substance_id);
        CREATE INDEX idx_dur_sub ON durations(substance_id);
        CREATE INDEX idx_bindings_sub ON bindings(substance_id);
        CREATE INDEX idx_bindings_target ON bindings(target);
        CREATE INDEX idx_cyp_norm ON cyp_roles(norm_name);
        CREATE INDEX idx_cyp_path ON cyp_roles(pathway);
        CREATE INDEX idx_effects_sub ON substance_effects(substance_id);
        """
    )


def build(sources_dir: Path, out_db: Path, out_licenses: Path) -> None:
    if out_db.exists():
        out_db.unlink()
    out_db.parent.mkdir(parents=True, exist_ok=True)

    conn = sqlite3.connect(str(out_db))
    init_schema(conn)
    cur = conn.cursor()

    # Sources provenance table
    sources_meta = [
        ("literature", "Published Pharmacology", "Public factual parameters / Peer-reviewed literature", None, 0),
        ("psychonautwiki", "PsychonautWiki", "CC BY-SA 4.0", "https://psychonautwiki.org", 1),
        ("tripsit", "TripSit Factsheets", "Open reference factsheet data", "https://tripsit.me", 2),
        ("openfda", "openFDA / FDA GSRS", "US Public Domain / CC0 1.0", "https://open.fda.gov", 3),
        ("pubchem", "NCBI PubChem", "US Public Domain", "https://pubchem.ncbi.nlm.nih.gov", 4),
        ("wikidata", "Wikidata", "CC0 1.0 Universal", "https://www.wikidata.org", 5),
    ]
    cur.executemany("INSERT INTO sources VALUES (?,?,?,?,?)", sources_meta)

    pop_map = load_json(sources_dir / "wikipedia-popularity.json") if (sources_dir / "wikipedia-popularity.json").exists() else {}
    pubchem_props = load_json(sources_dir / "pubchem-properties.json") if (sources_dir / "pubchem-properties.json").exists() else {}
    pubchem_cids = load_json(sources_dir / "pubchem-cids.json") if (sources_dir / "pubchem-cids.json").exists() else {}
    wikidata_names = (load_json(sources_dir / "localized-names-wikidata.json").get("names", {})
                      if (sources_dir / "localized-names-wikidata.json").exists() else {})

    # Build lowercase popularity lookup
    pop_norm: dict[str, float] = {}
    for k, v in pop_map.items():
        if isinstance(v, dict):
            score = float(v.get("score") or 0.0)
            pop_norm[norm_key(k)] = max(pop_norm.get(norm_key(k), 0.0), score)
            art = v.get("article")
            if art:
                pop_norm[norm_key(art)] = max(pop_norm.get(norm_key(art), 0.0), score)

    # Substance registry: norm_name -> id
    sub_ids: dict[str, int] = {}
    used_slugs: set[str] = set()

    def unique_slug(name: str) -> str:
        base = slugify(name)
        s = base
        i = 2
        while s in used_slugs:
            s = f"{base}-{i}"
            i += 1
        used_slugs.add(s)
        return s

    def ensure_substance(
        name: str,
        category: str = "Other",
        source_slug: str = "literature",
        default_route: str = "oral",
        summary: str | None = None,
        source_url: str | None = None,
        is_approved: int = 0,
        medical_category: str | None = None,
        regulatory_status: str | None = None,
        atc_primary: str | None = None,
        who_essential: int = 0,
        pubchem_cid: int | None = None,
        cas: str | None = None,
        unii: str | None = None,
        inchikey: str | None = None,
        smiles: str | None = None,
        formula: str | None = None,
        mw: float | None = None,
        display_class: str = "recreational",
    ) -> int:
        clean = name.strip()
        nk = norm_key(clean)
        if nk in sub_ids:
            sid = sub_ids[nk]
            # Merge missing metadata cleanly
            cur.execute(
                """
                UPDATE substances SET
                    category = CASE WHEN category = 'Other' AND ? != 'Other' THEN ? ELSE category END,
                    summary = COALESCE(summary, ?),
                    medical_category = COALESCE(medical_category, ?),
                    is_approved_medicine = MAX(is_approved_medicine, ?),
                    who_essential = MAX(who_essential, ?),
                    regulatory_status = COALESCE(regulatory_status, ?),
                    atc_primary = COALESCE(atc_primary, ?),
                    pubchem_cid = COALESCE(pubchem_cid, ?),
                    cas = COALESCE(cas, ?),
                    unii = COALESCE(unii, ?),
                    inchikey = COALESCE(inchikey, ?),
                    smiles = COALESCE(smiles, ?),
                    formula = COALESCE(formula, ?),
                    molecular_weight = COALESCE(molecular_weight, ?),
                    source_url = COALESCE(source_url, ?),
                    display_class = CASE WHEN ? = 'medical_rx' AND is_approved_medicine = 1 THEN 'dual_use' ELSE display_class END
                WHERE id = ?
                """,
                (
                    category, category, summary, medical_category, is_approved, who_essential,
                    regulatory_status, atc_primary, pubchem_cid, cas, unii, inchikey, smiles,
                    formula, mw, source_url, display_class, sid,
                ),
            )
            return sid

        # Resolve PubChem properties if CID or InChIKey available
        if not pubchem_cid and inchikey and inchikey in pubchem_cids:
            pubchem_cid = pubchem_cids[inchikey].get("cid")
        pc = pubchem_props.get(str(pubchem_cid)) if pubchem_cid else None
        xlogp = tpsa = hbd = hba = iupac = None
        if pc:
            formula = formula or pc.get("formula")
            mw = mw or pc.get("molecular_weight")
            xlogp = pc.get("xlogp")
            tpsa = pc.get("tpsa")
            hbd = pc.get("hbd")
            hba = pc.get("hba")
            iupac = pc.get("iupac")

        pop = pop_norm.get(nk, 0.0)
        cur.execute(
            """
            INSERT INTO substances (
                slug, canonical_name, norm_name, psid, category, medical_category,
                display_class, regulatory_status, is_approved_medicine, who_essential,
                atc_primary, default_route, summary, popularity, pubchem_cid, cas, unii,
                inchikey, smiles, formula, molecular_weight, xlogp, tpsa, hbd, hba,
                iupac, source_slug, source_url
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            (
                unique_slug(clean), clean, nk, make_psid(clean, inchikey), category, medical_category,
                display_class, regulatory_status, is_approved, who_essential, atc_primary,
                default_route, summary, pop, pubchem_cid, cas, unii, inchikey, smiles,
                formula, mw, xlogp, tpsa, hbd, hba, iupac, source_slug, source_url,
            ),
        )
        sid = cur.lastrowid
        sub_ids[nk] = sid
        return sid

    def add_alias(sid: int, alias: str, lang: str | None = None, kind: str = "synonym") -> None:
        if not alias or not isinstance(alias, str):
            return
        a = alias.strip()
        if not a or len(a) > 120:
            return
        cur.execute(
            "INSERT OR IGNORE INTO aliases (substance_id, alias, norm_alias, lang, kind) VALUES (?,?,?,?,?)",
            (sid, a, norm_key(a), lang, kind),
        )

    # 1. Ingest open-pharma-catalog.json (FDA GSRS — Public Domain / CC0)
    opc_path = sources_dir / "open-pharma-catalog.json"
    opc_enrichment = {}
    if opc_path.exists():
        opc = load_json(opc_path)
        opc_enrichment = {norm_key(k): v for k, v in opc.get("existing_enrichment", {}).items()}
        for item in opc.get("new_substances", []):
            cname = item.get("canonical_name")
            if not cname:
                continue
            cat = normalize_category(item.get("category") or item.get("medical_category"))
            sid = ensure_substance(
                cname,
                category=cat,
                source_slug="openfda",
                default_route=normalize_route(item.get("default_route")),
                is_approved=int(item.get("is_approved_medicine") or 0),
                medical_category=item.get("medical_category"),
                regulatory_status=item.get("regulatory_status"),
                atc_primary=item.get("atc_primary"),
                who_essential=int(item.get("who_essential") or 0),
                pubchem_cid=item.get("pubchem_cid"),
                cas=item.get("cas"),
                unii=item.get("unii"),
                inchikey=item.get("inchikey"),
                smiles=item.get("smiles"),
                formula=item.get("formula"),
                mw=item.get("molecular_weight"),
                display_class="medical_rx" if item.get("regulatory_status") == "rx" else "otc",
            )
            for syn in item.get("synonyms", [])[:10]:
                add_alias(sid, syn, kind="brand_or_synonym")

    # 2. Ingest psychonautwiki.json (CC BY-SA 4.0)
    pw_path = sources_dir / "psychonautwiki.json"
    if pw_path.exists():
        pw_list = load_json(pw_path)
        for rec in pw_list:
            sub = rec.get("substance", {})
            name = sub.get("name")
            if not name:
                continue
            cat = normalize_category(sub.get("category"))
            enrich = opc_enrichment.get(norm_key(name), {})
            routes = sub.get("routes", [])
            def_route = normalize_route(sub.get("defaultRoute"))
            # Prefer oral if oral route exists and PW marked insufflated accidentally
            if def_route == "insufflation" and any(normalize_route(r.get("route")) == "oral" for r in routes):
                def_route = "oral"
            urls = sub.get("sources") or []
            sid = ensure_substance(
                name,
                category=cat,
                source_slug="psychonautwiki",
                default_route=def_route,
                summary=sub.get("psychonautWikiSummary"),
                source_url=urls[0] if urls else None,
                is_approved=int(enrich.get("is_approved_medicine") or 0),
                medical_category=enrich.get("medical_category"),
                atc_primary=enrich.get("atc_primary"),
                who_essential=int(enrich.get("who_essential") or 0),
                display_class="dual_use" if enrich.get("is_approved_medicine") else "recreational",
            )
            for al in sub.get("aliases", [])[:16]:
                add_alias(sid, al, kind="alias")
            for eff in sub.get("effects", [])[:25]:
                if isinstance(eff, str) and eff.strip():
                    cur.execute(
                        "INSERT OR IGNORE INTO substance_effects VALUES (?,?,?)",
                        (sid, eff.strip(), "psychonautwiki"),
                    )
            for r in routes:
                rk = normalize_route(r.get("route"))
                unit = r.get("unit") or "mg"
                doses = r.get("doses") or {}
                if doses:
                    light = doses.get("light") or {}
                    common = doses.get("common") or {}
                    strong = doses.get("strong") or {}
                    cur.execute(
                        """
                        INSERT OR REPLACE INTO dose_ranges VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
                        """,
                        (
                            sid, rk, "psychonautwiki", unit,
                            doses.get("threshold"),
                            light.get("lower"), light.get("upper"),
                            common.get("lower"), common.get("upper"),
                            strong.get("lower"), strong.get("upper"),
                            doses.get("heavy"), None,
                        ),
                    )
                dur = r.get("duration") or {}
                if dur:
                    def pair(key: str) -> tuple[float | None, float | None]:
                        d = dur.get(key)
                        if isinstance(d, dict):
                            return d.get("min"), d.get("max")
                        return None, None
                    on = pair("onset")
                    co = pair("comeup")
                    pk = pair("peak")
                    of = pair("offset")
                    ag = pair("afterglow")
                    tt = pair("total")
                    cur.execute(
                        """
                        INSERT OR REPLACE INTO durations VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                        """,
                        (sid, rk, "psychonautwiki", on[0], on[1], co[0], co[1], pk[0], pk[1],
                         of[0], of[1], ag[0], ag[1], tt[0], tt[1]),
                    )

    # 3. Ingest tripsit.json (open reference factsheets)
    ts_path = sources_dir / "tripsit.json"
    if ts_path.exists():
        ts = load_json(ts_path)
        for key, item in ts.items():
            if not isinstance(item, dict):
                continue
            name = item.get("pretty_name") or item.get("name") or key
            cat = normalize_category(item.get("categories"))
            enrich = opc_enrichment.get(norm_key(name), {})
            links = item.get("links") or {}
            src_url = links.get("experiences") or links.get("tihkal") or links.get("pihkal") or f"https://drugs.tripsit.me/{slugify(name)}"
            sid = ensure_substance(
                name,
                category=cat,
                source_slug="tripsit",
                source_url=src_url,
                is_approved=int(enrich.get("is_approved_medicine") or 0),
                medical_category=enrich.get("medical_category"),
                atc_primary=enrich.get("atc_primary"),
                who_essential=int(enrich.get("who_essential") or 0),
                display_class="dual_use" if enrich.get("is_approved_medicine") else "recreational",
            )
            for al in item.get("aliases", [])[:14]:
                add_alias(sid, al, kind="alias")
            for eff in item.get("formatted_effects", [])[:25]:
                if isinstance(eff, str) and eff.strip():
                    cur.execute(
                        "INSERT OR IGNORE INTO substance_effects VALUES (?,?,?)",
                        (sid, eff.strip(), "tripsit"),
                    )
            fd = item.get("formatted_dose")
            if isinstance(fd, dict):
                for r_name, tiers in fd.items():
                    if not isinstance(tiers, dict):
                        continue
                    rk = normalize_route(r_name)
                    def tier_pair(k: str) -> tuple[float | None, float | None, str | None]:
                        raw = tiers.get(k)
                        if not isinstance(raw, str):
                            return None, None, None
                        lo, hi, u = parse_range_str(raw)
                        _, parsed_u = parse_number_unit(raw)
                        return lo, hi, parsed_u
                    th = tier_pair("Threshold")
                    lt = tier_pair("Light")
                    cm = tier_pair("Common")
                    st = tier_pair("Strong")
                    hv = tier_pair("Heavy")
                    unit = cm[2] or lt[2] or st[2] or hv[2] or "mg"
                    if any(x is not None for x in (th[0], lt[0], cm[0], st[0], hv[0])):
                        cur.execute(
                            """
                            INSERT OR REPLACE INTO dose_ranges VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
                            """,
                            (sid, rk, "tripsit", unit, th[0], lt[0], lt[1], cm[0], cm[1],
                             st[0], st[1], hv[0], item.get("dose_note")),
                        )
            # Parse TripSit formatted durations
            f_dur = item.get("formatted_duration")
            f_on = item.get("formatted_onset")
            f_ag = item.get("formatted_aftereffects")
            if isinstance(f_dur, dict) and isinstance(f_dur.get("value"), str):
                t0, t1, tu = parse_range_str(f_dur["value"])
                t_unit = f_dur.get("_unit") or tu or "hours"
                o0 = o1 = None
                if isinstance(f_on, dict) and isinstance(f_on.get("value"), str):
                    o0, o1, ou = parse_range_str(f_on["value"])
                    o_unit = f_on.get("_unit") or ou or "minutes"
                    o0, o1 = to_minutes(o0, o_unit, "minutes"), to_minutes(o1, o_unit, "minutes")
                a0 = a1 = None
                if isinstance(f_ag, dict) and isinstance(f_ag.get("value"), str):
                    a0, a1, au = parse_range_str(f_ag["value"])
                    a_unit = f_ag.get("_unit") or au or "hours"
                    a0, a1 = to_minutes(a0, a_unit, "hours"), to_minutes(a1, a_unit, "hours")
                tm0, tm1 = to_minutes(t0, t_unit, "hours"), to_minutes(t1, t_unit, "hours")
                if tm0 is not None or o0 is not None:
                    cur.execute(
                        """
                        INSERT OR REPLACE INTO durations VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                        """,
                        (sid, "oral", "tripsit", o0, o1, None, None, None, None, None, None, a0, a1, tm0, tm1),
                    )

    # 4. Ingest clean-room receptor_pk_core.json (published literature PK & bindings)
    rpk = load_json(REF_DATA / "receptor_pk_core.json")
    for c in rpk["compounds"]:
        name = c["name"]
        sid = ensure_substance(
            name,
            category=c.get("category", "Other"),
            source_slug="literature",
            mw=c.get("mw"),
        )
        hl = c.get("hl_min")
        if hl is not None:
            cur.execute(
                "INSERT OR REPLACE INTO half_lives VALUES (?,?,?,?,?)",
                (sid, float(hl), None, None, "literature"),
            )
        cur.execute(
            "INSERT OR REPLACE INTO pk_routes VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            (
                sid, "oral",
                c.get("tmax_min"),
                c.get("f"),
                c.get("vd_l_kg"),
                c.get("fu"),
                c.get("food_delay_min"),
                1 if c.get("zero_order") else 0,
                c.get("vmax_mg_min_ref"),
                c.get("weight_ref_kg"),
                "literature",
            ),
        )
        for b in c.get("bindings", []):
            cur.execute(
                "INSERT INTO bindings VALUES (?,?,?,?,?,?)",
                (sid, b["target"], b["kind"], float(b["nm"]), b.get("action"), "literature"),
            )
        for m in c.get("metabolites", []):
            cur.execute(
                "INSERT INTO active_metabolites VALUES (?,?,?,?,?,?)",
                (
                    sid, m["name"], float(m["formation_pct"]), float(m["potency_pct"]),
                    m.get("hl_min"), m.get("mechanism_vs_parent", "scaled"),
                ),
            )
        if c.get("mw") is not None:
            cur.execute(
                "UPDATE substances SET molecular_weight = COALESCE(molecular_weight, ?) WHERE id = ?",
                (float(c["mw"]), sid),
            )

    # 5. Ingest Wikidata localized names as searchable aliases (CC0)
    for cname, langs in wikidata_names.items():
        nk = norm_key(cname)
        sid = sub_ids.get(nk)
        if sid and isinstance(langs, dict):
            for lang, loc_name in langs.items():
                if isinstance(loc_name, str):
                    add_alias(sid, loc_name, lang=lang, kind="localized")

    # 6. Enrich PubChem chemistry for any substance whose name matches pubchem-cids / existing props
    # Also ensure existing_enrichment fills approved_medicine flags across matched substances
    for nk, enrich in opc_enrichment.items():
        sid = sub_ids.get(nk)
        if sid:
            cur.execute(
                """
                UPDATE substances SET
                    is_approved_medicine = MAX(is_approved_medicine, ?),
                    medical_category = COALESCE(medical_category, ?),
                    atc_primary = COALESCE(atc_primary, ?),
                    who_essential = MAX(who_essential, ?)
                WHERE id = ?
                """,
                (
                    int(enrich.get("is_approved_medicine") or 0),
                    enrich.get("medical_category"),
                    enrich.get("atc_primary"),
                    int(enrich.get("who_essential") or 0),
                    sid,
                ),
            )

    # 7. Ingest combination-products.json
    cp_path = sources_dir / "combination-products.json"
    if cp_path.exists():
        combos = load_json(cp_path).get("combinations", [])
        for c in combos:
            slug = c.get("slug") or slugify(c.get("canonical_name", ""))
            cname = c.get("canonical_name")
            if not cname:
                continue
            cur.execute(
                """
                INSERT OR IGNORE INTO combination_products
                (slug, canonical_name, display_name, unit_word, default_route, regulatory_status, aliases_json)
                VALUES (?,?,?,?,?,?,?)
                """,
                (
                    slug, cname, c.get("display_name") or cname,
                    c.get("unit_word") or "tablet",
                    normalize_route(c.get("default_route")),
                    c.get("regulatory_status"),
                    json.dumps(c.get("aliases", [])[:12], ensure_ascii=False),
                ),
            )
            cid = cur.lastrowid
            if cid:
                for comp in c.get("components", []):
                    cur.execute(
                        "INSERT INTO combination_components VALUES (?,?,?,?,?,?)",
                        (
                            cid, int(comp.get("position") or 0),
                            comp.get("substance") or "",
                            comp.get("amount_per_unit"),
                            comp.get("unit") or "mg",
                            normalize_route(comp.get("route")),
                        ),
                    )

    # 8. Ingest clean-room reference tables
    ir = load_json(REF_DATA / "interaction_rules.json")
    for r in ir["rules"]:
        a, b = sorted([r["a"], r["b"]])
        cur.execute(
            "INSERT OR REPLACE INTO interaction_rules VALUES (?,?,?,?,?)",
            (a, b, r["severity"], r["summary"], r.get("escalate")),
        )
    for po in ir["pair_overrides"]:
        a, b = sorted([norm_key(po["a"]), norm_key(po["b"])])
        cur.execute(
            "INSERT OR REPLACE INTO pair_overrides VALUES (?,?,?,?,?)",
            (a, b, po["verdict"], po["summary"], po.get("metabolite")),
        )
    for sub_name, classes in ir["substance_classes"].items():
        for cls in classes:
            cur.execute("INSERT OR IGNORE INTO substance_interaction_classes VALUES (?,?)", (norm_key(sub_name), cls))
    for cat_name, classes in ir["category_classes"].items():
        for cls in classes:
            cur.execute("INSERT OR IGNORE INTO category_interaction_classes VALUES (?,?)", (cat_name, cls))

    cyp = load_json(REF_DATA / "cyp_ddi_roles.json")
    for r in cyp["roles"]:
        cur.execute(
            "INSERT INTO cyp_roles VALUES (?,?,?,?,?,?,?,?,?)",
            (
                norm_key(r["substance"]), r["pathway"], r["role"], r["strength"],
                r.get("fm"), int(r.get("is_prodrug_activation") or 0),
                r.get("kinetics"), r.get("washout_hours"), r.get("note"),
            ),
        )

    benzo = load_json(REF_DATA / "benzo_equivalence.json")
    for e in benzo["entries"]:
        cur.execute(
            "INSERT OR REPLACE INTO benzo_equivalents VALUES (?,?,?,?,?,?,?,?)",
            (
                e["name"], norm_key(e["name"]), float(e["equiv_dose_mg"]),
                e.get("range_text"), e.get("half_life_hours"),
                e.get("active_metabolites"), 1 if e.get("cited", True) else 0, e["source"],
            ),
        )

    opioid = load_json(REF_DATA / "opioid_mme.json")
    for e in opioid["entries"]:
        cur.execute(
            "INSERT OR REPLACE INTO opioid_mme VALUES (?,?,?,?,?)",
            (e["name"], norm_key(e["name"]), e.get("mme_per_mg"), e["convertibility"], e["note"]),
        )

    ester = load_json(REF_DATA / "ester_pk.json")
    for e in ester["esters"]:
        cur.execute(
            "INSERT OR REPLACE INTO ester_pk VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
            (
                e["id"], e["analyte"], e["name"], e["route"], e["canonical_unit"], e["alt_unit"],
                float(e["alt_factor"]), float(e["d"]), float(e["k1"]), float(e["k2"]), float(e["k3"]),
                int(e["typical_interval_days"]), e["source"],
            ),
        )

    pr = load_json(REF_DATA / "product_release.json")
    for p in pr["profiles"]:
        cur.execute(
            "INSERT INTO product_release (product, substance, release_form, half_life_minutes, inputs_json, note) VALUES (?,?,?,?,?,?)",
            (p["product"], p["substance"], p["release_form"], float(p["half_life_minutes"]),
             json.dumps(p["inputs"]), p.get("note")),
        )

    dc = load_json(REF_DATA / "drug_classes.json")
    for c in dc["classes"]:
        cur.execute(
            "INSERT OR REPLACE INTO drug_classes VALUES (?,?,?,?,?,?)",
            (c["slug"], c["name"], c["mechanism"], c["pk_summary"], c["cautions"], c["recovery"]),
        )

    eg = load_json(REF_DATA / "effect_glossary.json")
    for e in eg["effects"]:
        cur.execute(
            "INSERT OR REPLACE INTO effect_glossary VALUES (?,?,?,?)",
            (e["id"], e["domain"], e["name"], e["summary"]),
        )

    # Default drink presets (by-volume alcohol calculator)
    drinks = [
        ("beer_can", "Beer (can)", 5.0, 355.0, "Alcohol"),
        ("beer_pint", "Beer (pint)", 5.0, 473.0, "Alcohol"),
        ("ipa", "IPA", 6.8, 355.0, "Alcohol"),
        ("wine_glass", "Wine (glass)", 12.0, 150.0, "Alcohol"),
        ("prosecco", "Sparkling wine", 11.5, 125.0, "Alcohol"),
        ("spirit_shot", "Spirit (shot)", 40.0, 44.0, "Alcohol"),
        ("cider", "Cider", 4.5, 330.0, "Alcohol"),
        ("sake", "Sake (cup)", 15.0, 90.0, "Alcohol"),
    ]
    cur.executemany("INSERT OR REPLACE INTO drink_presets VALUES (?,?,?,?,?)", drinks)

    # Ensure key compounds have baseline dose ladders when missing from PW/TS (common meds/supps)
    fallback_doses = [
        ("Lisdexamfetamine", "oral", "literature", "mg", 10, 15, 20, 30, 50, 50, 70, 80, "Typical prescribed adult range 30-70 mg."),
        ("Sertraline", "oral", "literature", "mg", None, 25, 25, 50, 100, 100, 150, 200, "Typical prescribed range 25-200 mg/day."),
        ("Fluoxetine", "oral", "literature", "mg", None, 10, 10, 20, 40, 40, 60, 80, "Typical prescribed range 10-80 mg/day."),
        ("Escitalopram", "oral", "literature", "mg", None, 5, 5, 10, 15, 15, 20, 20, "Typical prescribed range 5-20 mg/day."),
        ("Venlafaxine", "oral", "literature", "mg", None, 37.5, 37.5, 75, 150, 150, 225, 300, "Typical prescribed range 37.5-225 mg/day."),
        ("Duloxetine", "oral", "literature", "mg", None, 20, 20, 30, 60, 60, 90, 120, "Typical prescribed range 20-120 mg/day."),
        ("Bupropion", "oral", "literature", "mg", None, 75, 100, 150, 300, 300, 400, 450, "Maximum daily dose typically 450 mg."),
        ("Melatonin", "oral", "literature", "mg", 0.3, 0.3, 0.5, 0.5, 3, 3, 5, 10, "Lower doses (0.3-1 mg) often match physiological levels."),
        ("Ibuprofen", "oral", "literature", "mg", None, 200, 200, 400, 600, 600, 800, 1200, "OTC single dose typically 200-400 mg."),
        ("Acetaminophen", "oral", "literature", "mg", None, 325, 500, 500, 650, 650, 1000, 1000, "Do not exceed labeled daily hepatic limit."),
        ("Cetirizine", "oral", "literature", "mg", None, 5, 5, 10, 10, 10, 20, 20, "Standard daily dose 10 mg."),
    ]
    for cname, rt, src, unit, th, l0, l1, c0, c1, s0, s1, hv, note in fallback_doses:
        sid = sub_ids.get(norm_key(cname))
        if sid:
            cur.execute(
                "INSERT OR IGNORE INTO dose_ranges VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                (sid, rt, src, unit, th, l0, l1, c0, c1, s0, s1, hv, note),
            )

    # Compute substance count & write meta
    count = cur.execute("SELECT COUNT(*) FROM substances").fetchone()[0]
    cur.execute("INSERT INTO meta VALUES ('schema_version', ?)", (str(SCHEMA_VERSION),))
    cur.execute("INSERT INTO meta VALUES ('substance_count', ?)", (str(count),))
    cur.execute("INSERT INTO meta VALUES ('builder', 'tools/build_catalog.py')",)
    conn.commit()
    conn.execute("VACUUM")
    conn.close()

    # Write DATA-LICENSES.txt
    licenses_text = """Tabletka Offline Substance Catalog — Data Sources & Licenses
==============================================================

Tabletka's bundled catalog (tabletka_catalog.db) is built exclusively from
open-licensed public datasets and published peer-reviewed reference tables.
No proprietary, restricted, or partner-gated databases are included.

1. PsychonautWiki
   License: Creative Commons Attribution-ShareAlike 4.0 (CC BY-SA 4.0)
   URL: https://psychonautwiki.org
   Content: Dose ranges, duration phases, aliases, categories, and summaries.

2. TripSit Factsheets
   License: Open reference factsheet data
   URL: https://tripsit.me
   Content: Supplementary aliases, effects, categories, and formatted dose/duration tables.

3. openFDA / FDA Global Substance Registration System (GSRS)
   License: US Public Domain / CC0 1.0
   URL: https://open.fda.gov
   Content: Approved medicine registry, ATC codes, UNII/CAS identifiers, regulatory status.
   Note: Does not imply FDA endorsement.

4. NCBI PubChem
   License: US Public Domain
   URL: https://pubchem.ncbi.nlm.nih.gov
   Content: Molecular formulas, weights, XLogP, TPSA, H-bond donors/acceptors, IUPAC names.

5. Wikidata
   License: CC0 1.0 Universal
   URL: https://www.wikidata.org
   Content: Multilingual generic substance names.

6. Published Clinical Reference Tables
   - Ashton, C.H. (2002). Benzodiazepines: How They Work and How to Withdraw (Table 1).
   - CDC Clinical Practice Guideline for Prescribing Opioids for Pain (2022) oral MME table (US Public Domain).
   - FDA ICH M12 Clinical Drug Interaction Studies Table (US Public Domain).
   - FDA prescribing information for extended-release formulation release profiles (US Public Domain).
   - Published 3-compartment depot pharmacokinetic fits for injectable estradiol and testosterone esters.
   - Standard textbook pharmacology parameters (Stahl, Goodman & Gilman, PDSP Ki database).

Notice: Tabletka is not medical advice. Pharmacokinetic, tolerance, and interaction
models are population estimates for personal record-keeping and educational reference.
"""
    out_licenses.write_text(licenses_text, encoding="utf-8")


def verify(out_db: Path) -> int:
    if not out_db.exists():
        print(f"ERROR: missing {out_db}", file=sys.stderr)
        return 1
    size_mb = out_db.stat().st_size / (1024 * 1024)
    conn = sqlite3.connect(str(out_db))
    checks = [
        ("substances", 1000),
        ("aliases", 1000),
        ("dose_ranges", 300),
        ("durations", 200),
        ("half_lives", 50),
        ("pk_routes", 50),
        ("bindings", 80),
        ("cyp_roles", 50),
        ("interaction_rules", 50),
        ("benzo_equivalents", 25),
        ("opioid_mme", 11),
        ("ester_pk", 9),
        ("product_release", 10),
        ("drug_classes", 15),
        ("effect_glossary", 40),
        ("combination_products", 500),
    ]
    failed = False
    print(f"Database: {out_db} ({size_mb:.2f} MB)")
    for table, minimum in checks:
        n = conn.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0]
        ok = n >= minimum
        if not ok:
            failed = True
        print(f"  [{'OK' if ok else 'FAIL'}] {table}: {n} (min {minimum})")
    if size_mb >= 15.0:
        print(f"  [FAIL] size {size_mb:.2f} MB >= 15 MB limit")
        failed = True
    # Check multi-source provenance
    src_counts = conn.execute("SELECT source_slug, COUNT(*) FROM dose_ranges GROUP BY source_slug").fetchall()
    print(f"  dose_ranges by source: {dict(src_counts)}")
    conn.close()
    return 1 if failed else 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--sources", type=Path, default=DEFAULT_SOURCES)
    ap.add_argument("--out", type=Path, default=OUT_DB)
    ap.add_argument("--licenses", type=Path, default=OUT_LICENSES)
    ap.add_argument("--verify", action="store_true", help="Only verify the existing DB")
    args = ap.parse_args()
    if args.verify:
        return verify(args.out)
    if not args.sources.is_dir():
        print(f"ERROR: sources dir not found: {args.sources}", file=sys.stderr)
        return 1
    build(args.sources, args.out, args.licenses)
    return verify(args.out)


if __name__ == "__main__":
    raise SystemExit(main())
