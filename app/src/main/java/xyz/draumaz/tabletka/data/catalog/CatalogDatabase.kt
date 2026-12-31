package xyz.draumaz.tabletka.data.catalog

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import xyz.draumaz.tabletka.domain.*
import xyz.draumaz.tabletka.engine.InteractionDatabase
import xyz.draumaz.tabletka.engine.InteractionRule
import xyz.draumaz.tabletka.engine.InteractionSeverity
import xyz.draumaz.tabletka.engine.PairOverride
import java.io.File
import java.io.FileOutputStream

/**
 * Immutable read-only wrapper over the bundled clean-room offline substance catalog
 * (`assets/tabletka_catalog.db`), copied once per schema/asset version on Dispatchers.IO.
 */
class CatalogDatabase(private val context: Context) {
    private var db: SQLiteDatabase? = null

    @Volatile var summaries: List<SubstanceSummary> = emptyList()
        private set
    @Volatile var byNormName: Map<String, SubstanceSummary> = emptyMap()
        private set
    @Volatile var byAliasNorm: Map<String, SubstanceSummary> = emptyMap()
        private set
    @Volatile var interactionDb: InteractionDatabase = InteractionDatabase(emptyList(), emptyList(), emptyMap(), emptyMap(), emptyList())
        private set
    @Volatile var benzoEquivalents: List<BenzoEquivalent> = emptyList()
        private set
    @Volatile var opioidMme: List<OpioidMmeEntry> = emptyList()
        private set
    @Volatile var esterProfiles: List<EsterPkProfile> = emptyList()
        private set
    @Volatile var releaseProfiles: List<ReleaseProfile> = emptyList()
        private set
    @Volatile var drugClasses: List<DrugClassGuide> = emptyList()
        private set
    @Volatile var effectGlossary: List<EffectConcept> = emptyList()
        private set
    @Volatile var drinkPresets: List<DrinkPreset> = emptyList()
        private set
    @Volatile var combinationProducts: List<CombinationProduct> = emptyList()
        private set
    @Volatile var isLoaded: Boolean = false
        private set

    private val detailCache = LinkedHashMap<Long, SubstanceDetail>(64, 0.75f, true)

    suspend fun ensureLoaded() = withContext(Dispatchers.IO) {
        if (isLoaded) return@withContext
        val dbFile = ensureCopiedFile()
        val opened = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        db = opened
        loadProjection(opened)
        loadReferenceTables(opened)
        isLoaded = true
    }

    private fun ensureCopiedFile(): File {
        val target = context.getDatabasePath(ASSET_DB_NAME)
        val prefs = context.getSharedPreferences("catalog_meta", Context.MODE_PRIVATE)
        val expectedVer = CATALOG_VERSION
        if (!target.exists() || prefs.getInt("version", -1) != expectedVer || target.length() < 10_000L) {
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, "$ASSET_DB_NAME.tmp")
            context.assets.open(ASSET_DB_NAME).use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output) }
            }
            if (target.exists()) target.delete()
            temp.renameTo(target)
            prefs.edit { putInt("version", expectedVer) }
        }
        return target
    }

    private fun loadProjection(opened: SQLiteDatabase) {
        val aliasMap = HashMap<Long, MutableList<String>>()
        opened.rawQuery("SELECT substance_id, alias FROM aliases", null).use { c ->
            while (c.moveToNext()) {
                val sid = c.getLong(0)
                val al = c.getString(1)
                aliasMap.getOrPut(sid) { mutableListOf() }.add(al)
            }
        }
        val hlMap = HashMap<Long, Double>()
        opened.rawQuery("SELECT substance_id, hl_minutes, hl_min, hl_max FROM half_lives", null).use { c ->
            while (c.moveToNext()) {
                val sid = c.getLong(0)
                val hl = HalfLife(
                    minutes = if (c.isNull(1)) null else c.getDouble(1),
                    minMinutes = if (c.isNull(2)) null else c.getDouble(2),
                    maxMinutes = if (c.isNull(3)) null else c.getDouble(3),
                ).representativeMinutes
                if (hl != null) hlMap[sid] = hl
            }
        }
        val list = ArrayList<SubstanceSummary>(1300)
        opened.rawQuery(
            """
            SELECT id, slug, canonical_name, norm_name, psid, category, medical_category,
                   display_class, regulatory_status, is_approved_medicine, who_essential,
                   atc_primary, default_route, popularity
            FROM substances ORDER BY popularity DESC, canonical_name ASC
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(2)
                val summary = SubstanceSummary(
                    id = id,
                    slug = c.getString(1),
                    canonicalName = name,
                    displayName = name,
                    normName = c.getString(3),
                    psid = c.getString(4),
                    category = SubstanceCategory.parse(c.getString(5)),
                    medicalCategory = c.getString(6),
                    displayClass = c.getString(7),
                    regulatoryStatus = c.getString(8),
                    isApprovedMedicine = c.getInt(9) != 0,
                    whoEssential = c.getInt(10) != 0,
                    atcPrimary = c.getString(11),
                    defaultRoute = RouteOfAdministration.parse(c.getString(12)),
                    popularity = c.getDouble(13),
                    aliases = aliasMap[id].orEmpty(),
                    halfLifeMinutes = hlMap[id],
                )
                list.add(summary)
            }
        }
        val normIdx = HashMap<String, SubstanceSummary>(list.size * 2)
        val alIdx = HashMap<String, SubstanceSummary>(list.size * 4)
        for (s in list) {
            normIdx[s.normName] = s
            for (al in s.aliases) {
                alIdx.putIfAbsent(al.trim().lowercase(), s)
            }
        }
        summaries = list
        byNormName = normIdx
        byAliasNorm = alIdx
    }

    private fun loadReferenceTables(opened: SQLiteDatabase) {
        val rules = mutableListOf<InteractionRule>()
        opened.rawQuery("SELECT class_a, class_b, severity, summary, escalate FROM interaction_rules", null).use { c ->
            while (c.moveToNext()) {
                val sev = InteractionSeverity.parse(c.getString(2)) ?: continue
                rules.add(InteractionRule(c.getString(0), c.getString(1), sev, c.getString(3), c.getString(4)))
            }
        }
        val overrides = mutableListOf<PairOverride>()
        opened.rawQuery("SELECT norm_a, norm_b, verdict, summary, metabolite FROM pair_overrides", null).use { c ->
            while (c.moveToNext()) {
                overrides.add(PairOverride(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4)))
            }
        }
        val subClasses = HashMap<String, MutableSet<String>>()
        opened.rawQuery("SELECT norm_name, drug_class FROM substance_interaction_classes", null).use { c ->
            while (c.moveToNext()) subClasses.getOrPut(c.getString(0)) { mutableSetOf() }.add(c.getString(1))
        }
        val catClasses = HashMap<String, MutableSet<String>>()
        opened.rawQuery("SELECT category, drug_class FROM category_interaction_classes", null).use { c ->
            while (c.moveToNext()) catClasses.getOrPut(c.getString(0)) { mutableSetOf() }.add(c.getString(1))
        }
        val cypRoles = mutableListOf<CypRole>()
        opened.rawQuery(
            "SELECT norm_name, pathway, role, strength, fm, is_prodrug_activation, kinetics, washout_hours, note FROM cyp_roles",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                cypRoles.add(
                    CypRole(
                        substanceNorm = c.getString(0),
                        pathway = c.getString(1),
                        role = c.getString(2),
                        strength = c.getString(3),
                        fm = if (c.isNull(4)) null else c.getDouble(4),
                        isProdrugActivation = c.getInt(5) != 0,
                        kinetics = c.getString(6),
                        washoutHours = if (c.isNull(7)) null else c.getDouble(7),
                        note = c.getString(8),
                    )
                )
            }
        }
        interactionDb = InteractionDatabase(rules, overrides, subClasses, catClasses, cypRoles)

        val benzos = mutableListOf<BenzoEquivalent>()
        opened.rawQuery(
            "SELECT name, norm_name, equiv_dose_mg, range_text, half_life_hours, active_metabolites, cited, source FROM benzo_equivalents ORDER BY name",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                benzos.add(
                    BenzoEquivalent(
                        c.getString(0), c.getString(1), c.getDouble(2), c.getString(3),
                        c.getString(4), c.getString(5), c.getInt(6) != 0, c.getString(7),
                    )
                )
            }
        }
        benzoEquivalents = benzos

        val opioids = mutableListOf<OpioidMmeEntry>()
        opened.rawQuery("SELECT name, norm_name, mme_per_mg, convertibility, note FROM opioid_mme ORDER BY name", null).use { c ->
            while (c.moveToNext()) {
                val conv = when (c.getString(3)) {
                    "linear" -> OpioidConvertibility.LINEAR
                    "nonlinear" -> OpioidConvertibility.NONLINEAR
                    "transdermal" -> OpioidConvertibility.TRANSDERMAL
                    else -> OpioidConvertibility.EXCLUDED
                }
                opioids.add(
                    OpioidMmeEntry(
                        c.getString(0), c.getString(1),
                        if (c.isNull(2)) null else c.getDouble(2),
                        conv, c.getString(4),
                    )
                )
            }
        }
        opioidMme = opioids

        val esters = mutableListOf<EsterPkProfile>()
        opened.rawQuery(
            "SELECT id, analyte, name, route, canonical_unit, alt_unit, alt_factor, d, k1, k2, k3, typical_interval_days, source FROM ester_pk",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                esters.add(
                    EsterPkProfile(
                        c.getString(0), c.getString(1), c.getString(2), RouteOfAdministration.parse(c.getString(3)),
                        c.getString(4), c.getString(5), c.getDouble(6),
                        c.getDouble(7), c.getDouble(8), c.getDouble(9), c.getDouble(10),
                        c.getInt(11), c.getString(12),
                    )
                )
            }
        }
        esterProfiles = esters

        val releases = mutableListOf<ReleaseProfile>()
        opened.rawQuery("SELECT product, substance, release_form, half_life_minutes, inputs_json, note FROM product_release", null).use { c ->
            while (c.moveToNext()) {
                val arr = try { JsonCodec.parse(c.getString(4)) as? JsonValue.Arr } catch (_: Exception) { null }
                val inputs = arr?.items?.mapNotNull { n ->
                    val o = n as? JsonValue.Obj ?: return@mapNotNull null
                    ReleaseInput(
                        fraction = o.num("fraction") ?: 0.0,
                        lagMinutes = o.num("lag_minutes") ?: 0.0,
                        kind = o.str("kind") ?: "first_order",
                        param = o.num("param") ?: 0.02,
                    )
                }.orEmpty()
                releases.add(ReleaseProfile(c.getString(0), c.getString(1), c.getString(2), c.getDouble(3), inputs, c.getString(5)))
            }
        }
        releaseProfiles = releases

        val classes = mutableListOf<DrugClassGuide>()
        opened.rawQuery("SELECT slug, name, mechanism, pk_summary, cautions, recovery FROM drug_classes ORDER BY name", null).use { c ->
            while (c.moveToNext()) {
                classes.add(DrugClassGuide(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5)))
            }
        }
        drugClasses = classes

        val glossary = mutableListOf<EffectConcept>()
        opened.rawQuery("SELECT id, domain, name, summary FROM effect_glossary ORDER BY domain, name", null).use { c ->
            while (c.moveToNext()) {
                glossary.add(EffectConcept(c.getString(0), c.getString(1), c.getString(2), c.getString(3)))
            }
        }
        effectGlossary = glossary

        val drinks = mutableListOf<DrinkPreset>()
        opened.rawQuery("SELECT id, name, abv, volume_ml, substance FROM drink_presets", null).use { c ->
            while (c.moveToNext()) {
                drinks.add(DrinkPreset(c.getString(0), c.getString(1), c.getDouble(2), c.getDouble(3), c.getString(4)))
            }
        }
        drinkPresets = drinks

        val compMap = HashMap<Int, MutableList<CombinationComponent>>()
        opened.rawQuery("SELECT combo_id, position, substance_name, amount_per_unit, unit, route FROM combination_components ORDER BY position", null).use { c ->
            while (c.moveToNext()) {
                compMap.getOrPut(c.getInt(0)) { mutableListOf() }.add(
                    CombinationComponent(
                        c.getInt(1), c.getString(2),
                        if (c.isNull(3)) null else c.getDouble(3),
                        c.getString(4), RouteOfAdministration.parse(c.getString(5)),
                    )
                )
            }
        }
        val combos = mutableListOf<CombinationProduct>()
        opened.rawQuery("SELECT id, slug, canonical_name, display_name, unit_word, default_route, regulatory_status, aliases_json FROM combination_products", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                val al = try {
                    (JsonCodec.parse(c.getString(7) ?: "[]") as? JsonValue.Arr)?.items
                        ?.mapNotNull { (it as? JsonValue.Str)?.value }.orEmpty()
                } catch (_: Exception) { emptyList() }
                combos.add(
                    CombinationProduct(
                        id, c.getString(1), c.getString(2), c.getString(3), c.getString(4),
                        RouteOfAdministration.parse(c.getString(5)), c.getString(6), al, compMap[id].orEmpty(),
                    )
                )
            }
        }
        combinationProducts = combos
    }

    fun lookupSummary(name: String): SubstanceSummary? {
        val norm = name.trim().lowercase()
        return byNormName[norm] ?: byAliasNorm[norm]
    }

    /** Full detail lookup on demand (dose ladders, durations, PK, bindings, CYP, chemistry, effects). */
    fun resolveDetail(substanceId: Long): SubstanceDetail? {
        synchronized(detailCache) { detailCache[substanceId]?.let { return it } }
        val opened = db ?: return null
        val summary = summaries.firstOrNull { it.id == substanceId } ?: return null
        var desc: String? = null; var srcSlug = "literature"; var srcUrl: String? = null
        var cid: Long? = null; var cas: String? = null; var unii: String? = null
        var ik: String? = null; var smiles: String? = null; var formula: String? = null
        var mw: Double? = null; var xlogp: Double? = null; var tpsa: Double? = null
        var hbd: Int? = null; var hba: Int? = null; var iupac: String? = null

        opened.rawQuery(
            """
            SELECT summary, source_slug, source_url, pubchem_cid, cas, unii, inchikey,
                   smiles, formula, molecular_weight, xlogp, tpsa, hbd, hba, iupac
            FROM substances WHERE id = ?
            """.trimIndent(),
            arrayOf(substanceId.toString()),
        ).use { c ->
            if (c.moveToFirst()) {
                desc = c.getString(0); srcSlug = c.getString(1); srcUrl = c.getString(2)
                cid = if (c.isNull(3)) null else c.getLong(3)
                cas = c.getString(4); unii = c.getString(5); ik = c.getString(6)
                smiles = c.getString(7); formula = c.getString(8)
                mw = if (c.isNull(9)) null else c.getDouble(9)
                xlogp = if (c.isNull(10)) null else c.getDouble(10)
                tpsa = if (c.isNull(11)) null else c.getDouble(11)
                hbd = if (c.isNull(12)) null else c.getInt(12)
                hba = if (c.isNull(13)) null else c.getInt(13)
                iupac = c.getString(14)
            }
        }

        val doseRanges = HashMap<RouteOfAdministration, MutableList<DoseRange>>()
        opened.rawQuery(
            """
            SELECT route, source_slug, unit, threshold, light_min, light_max, common_min, common_max,
                   strong_min, strong_max, heavy, note
            FROM dose_ranges WHERE substance_id = ?
            """.trimIndent(),
            arrayOf(substanceId.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val r = RouteOfAdministration.parse(c.getString(0))
                doseRanges.getOrPut(r) { mutableListOf() }.add(
                    DoseRange(
                        unit = c.getString(2),
                        threshold = if (c.isNull(3)) null else c.getDouble(3),
                        lightMin = if (c.isNull(4)) null else c.getDouble(4),
                        lightMax = if (c.isNull(5)) null else c.getDouble(5),
                        commonMin = if (c.isNull(6)) null else c.getDouble(6),
                        commonMax = if (c.isNull(7)) null else c.getDouble(7),
                        strongMin = if (c.isNull(8)) null else c.getDouble(8),
                        strongMax = if (c.isNull(9)) null else c.getDouble(9),
                        heavy = if (c.isNull(10)) null else c.getDouble(10),
                        sourceSlug = c.getString(1),
                        note = c.getString(11),
                    )
                )
            }
        }

        val durations = HashMap<RouteOfAdministration, MutableList<DurationProfile>>()
        opened.rawQuery(
            """
            SELECT route, source_slug, onset_min, onset_max, comeup_min, comeup_max,
                   peak_min, peak_max, offset_min, offset_max, afterglow_min, afterglow_max,
                   total_min, total_max
            FROM durations WHERE substance_id = ?
            """.trimIndent(),
            arrayOf(substanceId.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                fun pair(i0: Int, i1: Int): DurationRange? {
                    if (c.isNull(i0) && c.isNull(i1)) return null
                    val lo = if (c.isNull(i0)) c.getDouble(i1) else c.getDouble(i0)
                    val hi = if (c.isNull(i1)) lo else c.getDouble(i1)
                    return DurationRange(lo, hi)
                }
                val r = RouteOfAdministration.parse(c.getString(0))
                durations.getOrPut(r) { mutableListOf() }.add(
                    DurationProfile(
                        onset = pair(2, 3), comeup = pair(4, 5), peak = pair(6, 7),
                        offset = pair(8, 9), afterglow = pair(10, 11), total = pair(12, 13),
                        sourceSlug = c.getString(1),
                    )
                )
            }
        }

        var hl: HalfLife? = null
        opened.rawQuery("SELECT hl_minutes, hl_min, hl_max, source_slug FROM half_lives WHERE substance_id = ?", arrayOf(substanceId.toString())).use { c ->
            if (c.moveToFirst()) {
                hl = HalfLife(
                    if (c.isNull(0)) null else c.getDouble(0),
                    if (c.isNull(1)) null else c.getDouble(1),
                    if (c.isNull(2)) null else c.getDouble(2),
                    c.getString(3),
                )
            }
        }

        val pkRoutes = HashMap<RouteOfAdministration, PkRouteProfile>()
        opened.rawQuery(
            "SELECT route, tmax_minutes, bioavailability, vd_l_kg, fu, food_delay_minutes, is_zero_order, vmax_mg_min_ref, weight_ref_kg, source_slug FROM pk_routes WHERE substance_id = ?",
            arrayOf(substanceId.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val r = RouteOfAdministration.parse(c.getString(0))
                pkRoutes[r] = PkRouteProfile(
                    r,
                    if (c.isNull(1)) null else c.getDouble(1),
                    if (c.isNull(2)) null else c.getDouble(2),
                    if (c.isNull(3)) null else c.getDouble(3),
                    if (c.isNull(4)) null else c.getDouble(4),
                    if (c.isNull(5)) null else c.getDouble(5),
                    c.getInt(6) != 0,
                    if (c.isNull(7)) null else c.getDouble(7),
                    if (c.isNull(8)) null else c.getDouble(8),
                    c.getString(9),
                )
            }
        }

        val bindings = mutableListOf<ReceptorBinding>()
        opened.rawQuery("SELECT target, kind, value_nm, action, source_slug FROM bindings WHERE substance_id = ? ORDER BY value_nm ASC", arrayOf(substanceId.toString())).use { c ->
            while (c.moveToNext()) {
                bindings.add(ReceptorBinding(c.getString(0), c.getString(1), c.getDouble(2), c.getString(3), c.getString(4)))
            }
        }

        val mets = mutableListOf<ActiveMetabolite>()
        opened.rawQuery("SELECT metabolite_name, formation_pct, potency_pct, hl_minutes, mechanism_vs_parent FROM active_metabolites WHERE substance_id = ?", arrayOf(substanceId.toString())).use { c ->
            while (c.moveToNext()) {
                mets.add(ActiveMetabolite(c.getString(0), c.getDouble(1), c.getDouble(2), if (c.isNull(3)) null else c.getDouble(3), c.getString(4)))
            }
        }

        val effects = mutableListOf<String>()
        opened.rawQuery("SELECT DISTINCT effect FROM substance_effects WHERE substance_id = ? ORDER BY effect", arrayOf(substanceId.toString())).use { c ->
            while (c.moveToNext()) effects.add(c.getString(0))
        }

        val cypFor = interactionDb.cypRoles.filter { it.substanceNorm == summary.normName }
        val classes = interactionDb.classesFor(summary.normName, summary.category).toList().sorted()
        val rels = releaseProfiles.filter { it.substance.equals(summary.canonicalName, true) }

        val detail = SubstanceDetail(
            summary = summary,
            description = desc,
            sourceSlug = srcSlug,
            sourceUrl = srcUrl,
            pubchemCid = cid,
            cas = cas,
            unii = unii,
            inchikey = ik,
            smiles = smiles,
            formula = formula,
            molecularWeight = mw,
            xlogp = xlogp,
            tpsa = tpsa,
            hbd = hbd,
            hba = hba,
            iupac = iupac,
            doseRanges = doseRanges,
            durations = durations,
            halfLife = hl,
            pkRoutes = pkRoutes,
            bindings = bindings,
            cypRoles = cypFor,
            activeMetabolites = mets,
            effects = effects,
            interactionClasses = classes,
            releaseProfiles = rels,
        )
        synchronized(detailCache) {
            if (detailCache.size > 80) detailCache.remove(detailCache.keys.first())
            detailCache[substanceId] = detail
        }
        return detail
    }

    /** Searches receptor binding targets across the whole catalog sorted by affinity. */
    fun searchByTarget(targetQuery: String): List<Triple<SubstanceSummary, ReceptorBinding, Double>> {
        val opened = db ?: return emptyList()
        val q = targetQuery.trim()
        val like = if (q.isEmpty()) "%" else "%$q%"
        val out = mutableListOf<Triple<SubstanceSummary, ReceptorBinding, Double>>()
        val byId = summaries.associateBy { it.id }
        opened.rawQuery(
            "SELECT substance_id, target, kind, value_nm, action, source_slug FROM bindings WHERE target LIKE ? ORDER BY value_nm ASC LIMIT 120",
            arrayOf(like),
        ).use { c ->
            while (c.moveToNext()) {
                val s = byId[c.getLong(0)] ?: continue
                val b = ReceptorBinding(c.getString(1), c.getString(2), c.getDouble(3), c.getString(4), c.getString(5))
                out.add(Triple(s, b, b.valueNm))
            }
        }
        return out
    }

    fun availableTargets(): List<String> {
        val opened = db ?: return emptyList()
        val out = mutableListOf<String>()
        opened.rawQuery("SELECT DISTINCT target FROM bindings ORDER BY target ASC", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    companion object {
        const val ASSET_DB_NAME = "tabletka_catalog.db"
        const val CATALOG_VERSION = 1
    }
}
