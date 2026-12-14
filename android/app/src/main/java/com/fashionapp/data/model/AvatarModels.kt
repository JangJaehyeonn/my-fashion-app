package com.fashionapp.data.model

// FR-46 내 아바타 만들기. Codes match the backend (AvatarSpec); labels are what the screen shows.

enum class AvatarGender(val label: String) { MALE("남성"), FEMALE("여성") }

enum class AvatarAgeGroup(val code: String, val label: String) {
    AGE_20S("20S", "20대"), AGE_30S("30S", "30대"), AGE_40S("40S", "40대"), AGE_50S("50S", "50대");

    companion object {
        fun parse(code: String?): AvatarAgeGroup? = entries.find { it.code == code }
    }
}

enum class AvatarShoulder(val label: String) { NARROW("좁음"), NORMAL("보통"), BROAD("넓음") }

enum class AvatarBelly(val label: String) { FLAT("납작"), NORMAL("보통"), ROUND("조금 나옴") }

enum class AvatarHair(val label: String) {
    SHORT("짧은 머리"), TWO_BLOCK("투블럭"), PERM("펌"), LONG("긴 머리"), BUZZ("삭발")
}

enum class AvatarFaceMood(val label: String) { SOFT("부드러운"), CHIC("시크한"), BRIGHT("밝은") }

enum class AvatarSkinTone(val label: String) { LIGHT("밝은 피부톤"), MEDIUM("중간 피부톤"), DEEP("어두운 피부톤") }

/** Body build by BMI (same rule as the backend AvatarBodyRules). */
enum class AvatarBuild(val label: String) {
    SLIM("마른 체형"), LEAN("날씬한 보통 체형"), AVERAGE("탄탄한 보통 체형"), STOCKY("다부진 체형"), HEAVY("큰 체형")
}

/**
 * The app shows the body sentence right away with the backend rule (ui-spec FR-46); the candidates response's
 * bodyDescription is still the reference. Integer comparison like the backend, so boundaries match exactly.
 */
object AvatarBodyRules {
    private val THRESHOLDS_X10 = intArrayOf(185, 230, 250, 300)
    private val BUILDS = arrayOf(AvatarBuild.SLIM, AvatarBuild.LEAN, AvatarBuild.AVERAGE, AvatarBuild.STOCKY)

    fun build(heightCm: Int, weightKg: Int): AvatarBuild {
        val scaledWeight = weightKg * 100_000L
        val heightSquared = heightCm.toLong() * heightCm
        THRESHOLDS_X10.forEachIndexed { i, t -> if (scaledWeight < t * heightSquared) return BUILDS[i] }
        return AvatarBuild.HEAVY
    }

    fun description(heightCm: Int, weightKg: Int, shoulder: AvatarShoulder, belly: AvatarBelly): String {
        val shoulderWord = when (shoulder) {
            AvatarShoulder.BROAD -> "어깨 넓은 "
            AvatarShoulder.NARROW -> "어깨 좁은 "
            AvatarShoulder.NORMAL -> ""
        }
        val bellyWord = when (belly) {
            AvatarBelly.ROUND -> "배가 조금 나온 "
            AvatarBelly.FLAT -> "배가 납작한 "
            AvatarBelly.NORMAL -> ""
        }
        return shoulderWord + bellyWord + build(heightCm, weightKg).label
    }
}

// POST /api/avatar/candidates
data class AvatarCandidatesRequest(
    val gender: String,
    val ageGroup: String,
    val heightCm: Int,
    val weightKg: Int,
    val shoulder: String,
    val belly: String,
    val hair: String,
    val faceMood: String,
    val skinTone: String
)

data class AvatarCandidate(val id: String, val imageUrl: String)

data class AvatarCandidates(
    val candidates: List<AvatarCandidate>,
    val build: String?,
    val bodyDescription: String?,
    // null when the server cannot read the weekly counter
    val remainingThisWeek: Int?
)

// POST /api/avatar
data class AvatarSelectRequest(val candidateId: String)

// GET /api/avatar
data class MyAvatar(
    val id: String?,
    val imageUrl: String,
    val gender: String?,
    val ageGroup: String?,
    val heightCm: Int?,
    val weightKg: Int?,
    val shoulder: String?,
    val belly: String?,
    val hair: String?,
    val faceMood: String?,
    val skinTone: String?,
    val build: String?,
    val bodyDescription: String?
)
