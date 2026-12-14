package com.example.core

/**
 * Release manifest ported directly from local/release.json (wasmdroid v0.0.1).
 * All SHA-256 digests and byte lengths are verified on-device before activation.
 */
data class ReleaseAsset(
    val name: String,
    val size: Long,
    val sha256: String,
    val key: String? = null
)

enum class HardwareSuitability {
    OPTIMAL_G81,
    HEAVY_CPU,
    HEAVY_GPU,
    NOT_RECOMMENDED_4GB
}

data class PhoneSnapshotProfile(
    val id: String,
    val label: String,
    val resolution: String,
    val cpus: Int,
    val suitability: HardwareSuitability,
    val advisory: String,
    val files: List<ReleaseAsset>
) {
    val totalBytes: Long get() = files.sumOf { it.size }
}

object ReleaseCatalog {
    const val TAG = "v0.0.1"
    const val BASE_URL = "https://github.com/Aditya1404Sal/wasmdroid/releases/download/v0.0.1/"
    const val CLOUD_URL = "https://wasmdroid.dev"

    val pageAsset = ReleaseAsset(
        name = "wasmdroid-page.zip",
        size = 15_053_275L,
        sha256 = "6daa8e78ab22555c44db313e0c12d55e1583e4ff0b9abcc0e6a0c3dc9d743460"
    )

    val imageAsset = ReleaseAsset(
        name = "android-25b3694716302df8.erofs",
        size = 983_195_648L,
        sha256 = "25b3694716302df89192b2b07dece3faf82a100e4ef8aae6566af6a4d2309847",
        key = "distros/android-25b3694716302df8.erofs"
    )

    val phoneProfiles: List<PhoneSnapshotProfile> = listOf(
        PhoneSnapshotProfile(
            id = "1080-4",
            label = "1080p · 4 CPUs",
            resolution = "1080p",
            cpus = 4,
            suitability = HardwareSuitability.OPTIMAL_G81,
            advisory = "Best fit for Helio G81 (2×A75 + 6×A55), Mali-G52 MC2 & 4 GB RAM.",
            files = listOf(
                ReleaseAsset(
                    name = "set-1080-4cpus-home.kwsnap.gz",
                    size = 289_305_143L,
                    sha256 = "eb1409b302f4ab9e2d26272f77e966f9b54f9d68add52155355760f7b57efd75",
                    key = "lineage/v6/1080/light/home.kwsnap.gz"
                ),
                ReleaseAsset(
                    name = "set-1080-4cpus-data.kwsparse.gz",
                    size = 6_567_882L,
                    sha256 = "e69b43ec7cd46cc08014bd95b0d4f56591ec884717bd6e17eaaccc54fcea2578",
                    key = "lineage/v6/1080/light/data.kwsparse.gz"
                )
            )
        ),
        PhoneSnapshotProfile(
            id = "1080-8",
            label = "1080p · 8 CPUs",
            resolution = "1080p",
            cpus = 8,
            suitability = HardwareSuitability.HEAVY_CPU,
            advisory = "Spawns 8 WASM threads; may contend with Android UI on 2×A75 clusters.",
            files = listOf(
                ReleaseAsset(
                    name = "set-1080-8cpus-home.kwsnap.gz",
                    size = 292_442_655L,
                    sha256 = "dcd74a066264f91d79fea85b61b8146a2863d19ea3e0fbac7cee0bf8e3a325f0",
                    key = "lineage/v6/1080/light-8/home.kwsnap.gz"
                ),
                ReleaseAsset(
                    name = "set-1080-8cpus-data.kwsparse.gz",
                    size = 6_520_172L,
                    sha256 = "06183d257cca7df524105eda36b74447dee0c4fe51e6cc1af076fcf001de94d9",
                    key = "lineage/v6/1080/light-8/data.kwsparse.gz"
                )
            )
        ),
        PhoneSnapshotProfile(
            id = "1440-4",
            label = "1440p · 4 CPUs",
            resolution = "1440p",
            cpus = 4,
            suitability = HardwareSuitability.HEAVY_GPU,
            advisory = "Higher virglrenderer fill-rate demand on Mali-G52 MC2 (2 shader cores).",
            files = listOf(
                ReleaseAsset(
                    name = "set-1440-4cpus-home.kwsnap.gz",
                    size = 263_815_941L,
                    sha256 = "f3f04bd6ef1d9f710666dff11958c15ad09343cac5464167407ac14444a4130e",
                    key = "lineage/v6/1440/light/home.kwsnap.gz"
                ),
                ReleaseAsset(
                    name = "set-1440-4cpus-data.kwsparse.gz",
                    size = 6_854_511L,
                    sha256 = "33a281d8a633e955e0f0d1e75e063cdfffca5e402840fd21dc27fd6c3e65643a",
                    key = "lineage/v6/1440/light/data.kwsparse.gz"
                )
            )
        ),
        PhoneSnapshotProfile(
            id = "1440-8",
            label = "1440p · 8 CPUs",
            resolution = "1440p",
            cpus = 8,
            suitability = HardwareSuitability.NOT_RECOMMENDED_4GB,
            advisory = "High RAM + GPU pressure; best reserved for 8 GB+ flagship devices.",
            files = listOf(
                ReleaseAsset(
                    name = "set-1440-8cpus-home.kwsnap.gz",
                    size = 270_828_237L,
                    sha256 = "1e8b774890e34ec8bae4151495a6006b882c9fb8d19a3c4b8939d18311b0ab97",
                    key = "lineage/v6/1440/light-8/home.kwsnap.gz"
                ),
                ReleaseAsset(
                    name = "set-1440-8cpus-data.kwsparse.gz",
                    size = 6_812_938L,
                    sha256 = "012bfe7565cc9406607328b30f480997230463fbf9ce8cbd2220eb20323ae7b8",
                    key = "lineage/v6/1440/light-8/data.kwsparse.gz"
                )
            )
        )
    )

    val allAssets: List<ReleaseAsset> =
        listOf(pageAsset, imageAsset) + phoneProfiles.flatMap { it.files }

    private val byKeyMap: Map<String, ReleaseAsset> =
        allAssets.mapNotNull { asset -> asset.key?.let { it to asset } }.toMap()

    fun findByKey(key: String): ReleaseAsset? = byKeyMap[key]

    fun recommendedPackAssets(): List<ReleaseAsset> =
        listOf(pageAsset, imageAsset) + phoneProfiles.first().files
}
