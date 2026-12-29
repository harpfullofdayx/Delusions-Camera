package com.delusions.camera.look

enum class Look(val label: String) {
    NONE("OFF"), GREY("GREY"), RED("RED"), NEGATIVE("NEGATIVE"), THERMAL("THERMAL"),
    WARM_FILM("WARM FILM"), CINEMATIC("CINEMATIC"), FADED("FADED"),
    NOIR("NOIR"), COLD_CITY("COLD CITY"), DREAM("DREAM"),
    TRIPWIRE("TRIPWIRE"), LSD_DREAM("LSD DREAM"), REDSHIFT("REDSHIFT"),
    GLITCH("GLITCH.exe"), LUCID("LUCID"), ACID_VISION("ACID VISION"),
    AFTERIMAGE("AFTERIMAGE"), SOLARIS("SOLARIS"), CHROMA("CHROMA"),
    VOID("VOID"), VAPOR("VAPOR"), PIXEL_SOUL("PIXEL SOUL"),
    INFRARED("INFRARED"), FILM_35MM("35MM"), KODACHROME("KODACHROME"), PORTRA_400("PORTRA 400"),
    BLEACH_BYPASS("BLEACH BYPASS"), X_RAY_DREAM("X-RAY DREAM"),
    FALSE_MEMORY("FALSE MEMORY"), HALATION("HALATION"), SOFT_FOCUS("SOFT FOCUS"), BLOOM("BLOOM"),
    HAZE("HAZE"), GHOSTING("GHOSTING"), DATAMOSH("DATAMOSH"), RGB_SPLIT("RGB SPLIT"),
    VHS("VHS"), PIXEL_SORT("PIXEL SORT"), SCANLINES("SCANLINES"),
    PRISM("PRISM"), LIQUID_CHROME("LIQUID CHROME"), PAPER_MOON("PAPER MOON"),
    NIGHT_BLOOM("NOCTILUX"), SOLAR_FLARE("SOLAR FLARE"), TOPOGRAPHIC("TOPOGRAPHIC"),
    ECHO_MAP("ECHO MAP"), MONOLITH("MONOLITH"),
    DREAMSTATE("DREAMSTATE"), CHROMA_FOG("CHROMA FOG"),
    AFTER_HOURS("AFTER HOURS"), DAYDREAM("DAYDREAM"), BLUE_HOUR("BLUE HOUR"), RED_ROOM("RED ROOM"),
    OIL_SLICK("OIL SLICK"), FROST("FROST"), MERCURY("MERCURY"), ARCHIVE("ARCHIVE"),
    GHOST_FRAME("GHOST FRAME"), PRISMATIC("PRISMATIC"), DEAD_NATURE("DEAD NATURE"), PARALLAX("PARALLAX"),
    SEVENTY("SEVENTY"), SILVER_SCREEN("SILVER SCREEN"), TOKYO_98("TOKYO 98"), TUNGSTEN("TUNGSTEN"),
    HALO("HALO"), SALVATION("SALVATION"), CROSSFADE("CROSSFADE"), DEEPWATER("DEEPWATER"), PRINT_ERROR("PRINT ERROR"),
    SOLARIZE("SOLARIZE"), CRT_PHOSPHOR("CRT PHOSPHOR"), PIXEL_MELT("PIXEL MELT"),
    WHITE_TRASH("WHITE TRASH"), SHADEWAVE("SHADEWAVE"), PHOSPHOROUS("PHOSPHOROUS"), DYINGLIGHT("DYINGLIGHT"), BLACKSTAR("BLACKSTAR"),
    DISSOCIATE("DISSOCIATE"), DETACHED("DETACHED"), NEVER_YOUNG("NEVER YOUNG"), DISCARDED("DISCARDED"), COTARD("COTARD"),
    CAMEL_BROWN("CAMEL BROWN"), RHOTMANS_RED("RHOTMANS RED"), TTDL("TTDL"), ESSENCE("ESSENCE"), FRACTURE("FRACTURE"), WRONG("WRONG"), ELSEWHEN("ELSEWHEN"), FRIENDS("FRIENDS"), DISSOLVE("DISSOLVE"), SCAR_TISSUE("SCAR TISSUE"), DOLLIE("DOLLIE"), HANDLE("HANDLE"),
;

    fun next(): Look {
        val all = catalogLooks
        val index = all.indexOf(this)
        return if (index < 0) all.first() else all[(index + 1) % all.size]
    }

    companion object {
        // Retired looks remain in the enum so old profiles and backups still deserialize.
        val retiredLooks = setOf(
            LUCID, REDSHIFT, AFTERIMAGE, CHROMA, GHOSTING, PRISM, DISSOCIATE, COTARD,
            LIQUID_CHROME, BLOOM, HAZE, NIGHT_BLOOM, SCANLINES, HALO,
            PIXEL_SOUL, ECHO_MAP, SOFT_FOCUS, TRIPWIRE, SOLARIS,
            ACID_VISION, VAPOR, PAPER_MOON
        )
        val catalogLooks: List<Look> = values().filterNot { it in retiredLooks }
    }

    val category: LookCategory
        get() = when (this) {
            NONE, GREY, RED, NEGATIVE, THERMAL, NOIR -> LookCategory.CORE
            WARM_FILM, CINEMATIC, FADED, FILM_35MM, KODACHROME, PORTRA_400,
            BLEACH_BYPASS, FALSE_MEMORY, ARCHIVE, SEVENTY, SILVER_SCREEN, TOKYO_98 -> LookCategory.FILM
            COLD_CITY, DREAM, LSD_DREAM, ACID_VISION, VOID, VAPOR, INFRARED,
            X_RAY_DREAM, DEAD_NATURE, AFTER_HOURS, DAYDREAM, BLUE_HOUR, RED_ROOM,
            TUNGSTEN, CROSSFADE, DEEPWATER, REDSHIFT, SOLARIS, LUCID -> LookCategory.COLOR
            HALATION, BLOOM, HAZE, SOLAR_FLARE, NIGHT_BLOOM -> LookCategory.LIGHT
            SOFT_FOCUS, FROST, PRISM, PRISMATIC, OIL_SLICK, LIQUID_CHROME, MERCURY -> LookCategory.OPTICAL
            GLITCH, AFTERIMAGE, CHROMA, GHOSTING, DATAMOSH, RGB_SPLIT, VHS,
            PIXEL_SORT, GHOST_FRAME, PARALLAX, PRINT_ERROR, PIXEL_MELT -> LookCategory.GLITCH
            PIXEL_SOUL, SCANLINES, TOPOGRAPHIC, ECHO_MAP, CRT_PHOSPHOR, SCAR_TISSUE, DOLLIE -> LookCategory.TEXTURE
            TRIPWIRE, PAPER_MOON, MONOLITH, DREAMSTATE, CHROMA_FOG, SOLARIZE -> LookCategory.EXPERIMENTAL
            WHITE_TRASH, SHADEWAVE, PHOSPHOROUS, DYINGLIGHT, BLACKSTAR, DISSOLVE -> LookCategory.TEST
            HANDLE -> LookCategory.TRIP
            DISSOCIATE, DETACHED, NEVER_YOUNG, DISCARDED, COTARD, CAMEL_BROWN, RHOTMANS_RED,
            HALO, TTDL, ESSENCE, SALVATION, FRACTURE, WRONG, ELSEWHEN, FRIENDS -> LookCategory.ECSTATIC
        }
}

enum class LookCategory(val label: String) {
    CORE("CORE"), FILM("FILM"), COLOR("COLOR"), LIGHT("LIGHT"),
    OPTICAL("OPTICAL"), GLITCH("GLITCH"), TEXTURE("TEXTURE"),
    EXPERIMENTAL("EXPERIMENTAL"), TEST("TEST"), ECSTATIC("ECSTATIC"), TRIP("TRIP")
}

class ThermalStop(val pos: Float, val r: Int, val g: Int, val b: Int)

object LookTables {
    const val LUMA_R = 2126
    const val LUMA_G = 7152
    const val LUMA_B = 722
    const val LUMA_SCALE = 10000
    val THERMAL_STOPS = listOf(
        ThermalStop(0.00f,0,0,40), ThermalStop(0.25f,90,0,150),
        ThermalStop(0.50f,220,40,60), ThermalStop(0.75f,255,170,0),
        ThermalStop(1.00f,255,255,220)
    )
    fun lumaIndex(r:Int,g:Int,b:Int)=(LUMA_R*r+LUMA_G*g+LUMA_B*b+LUMA_SCALE/2)/LUMA_SCALE
    fun colorAt(look:Look,index:Int):Int {
        val v=index.coerceIn(0,255)
        val rgb=when(look) {
            Look.NONE,Look.GREY -> Triple(v,v,v)
            Look.RED -> Triple(v,0,0)
            Look.THERMAL -> {
                val t=v/255f; val s=THERMAL_STOPS
                var i=0; while(i<s.size-2 && t>s[i+1].pos)i++
                val a=s[i];val b=s[i+1];val f=((t-a.pos)/(b.pos-a.pos)).coerceIn(0f,1f)
                Triple(mix(a.r,b.r,f),mix(a.g,b.g,f),mix(a.b,b.b,f))
            }
            else -> Triple(v,v,v)
        }
        return (0xFF shl 24) or (rgb.first shl 16) or (rgb.second shl 8) or rgb.third
    }
    fun lut(look:Look)=IntArray(256){colorAt(look,it)}
    private fun mix(a:Int,b:Int,t:Float)=((a+(b-a)*t)+0.5f).toInt().coerceIn(0,255)
}
