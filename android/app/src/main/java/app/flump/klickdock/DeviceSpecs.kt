package app.flump.klickdock

/** What each tried screen's real device is made of. */
object DeviceSpecs {
    class Spec(row: String) {
        private val f = row.split('|')
        val out = f[0]; val android = f[1]; val inches = f[2]; val panel = f[3]; val hz = f[4]
        val ram = f[5]; val storage = f[6]; val card = f[7] == "y"
        val chip = f[8]; val maker = f[9]; val battery = f[10]; val watts = f[11]
        val rear = f[12]; val front = f[13]; val grams = f[14]
    }

    // out|Android|inches|panel|Hz|RAM GB|storage|card|chip|maker|mAh|watts|rear MP|front MP|grams
    private val ROWS = mapOf(
        "a15" to "Dec 2023|14|6.5|AMOLED|90|4–8|128–256 GB|y|Helio G99|MediaTek|5000|25|50|13|200",
        "a16" to "Nov 2024|14|6.7|AMOLED|90|4–8|128–256 GB|y|Helio G99|MediaTek|5000|25|50|13|200",
        "a07" to "Aug 2025|15|6.7|LCD|90|4–8|64–256 GB|y|Helio G99|MediaTek|5000|25|50|8|184",
        "r13c" to "Nov 2023|13|6.74|LCD|90|4–8|128–256 GB|y|Helio G85|MediaTek|5000|18|50|8|192",
        "r14c" to "Aug 2024|14|6.88|LCD|120|4–8|128–256 GB|y|Helio G81|MediaTek|5160|18|50|13|204",
        "rn13" to "Jan 2024|13|6.67|AMOLED|120|6–12|128–512 GB|y|Dimensity 6080|MediaTek|5000|33|108|16|174.5",
        "f6p" to "May 2024|14|6.67|AMOLED|120|12–16|256 GB–1 TB|n|Snapdragon 8 Gen 2|Qualcomm|5000|120|50|16|209",
        "t4x" to "Mar 2025|15|6.72|LCD|120|6–8|128–256 GB|n|Dimensity 7300|MediaTek|6500|44|50|8|204",
        "a3p" to "Jun 2024|14|6.67|LCD|120|6–8|128–256 GB|y|Dimensity 6300|MediaTek|5100|45|50|8|186",
        "ce4" to "Apr 2024|14|6.7|AMOLED|120|8|128–256 GB|y|Snapdragon 7 Gen 3|Qualcomm|5500|100|50|16|186",
        "n6" to "Apr 2026|16|6.78|AMOLED|165|8–12|256–512 GB|n|Snapdragon 8s Gen 4|Qualcomm|9000|80|50|32|217",
        "e60" to "Apr 2025|15|6.67|P-OLED|120|8–12|256–512 GB|y|Dimensity 7300|MediaTek|5200|68|50|32|180",
        "s24u" to "Jan 2024|14|6.8|AMOLED|120|12|256 GB–1 TB|n|Snapdragon 8 Gen 3|Qualcomm|5000|45|200|12|232",
        "s26u" to "Mar 2026|16|6.9|AMOLED|120|12–16|256 GB–1 TB|n|Snapdragon 8 Elite Gen 5|Qualcomm|5000|60|200|12|214",
        "p10" to "Aug 2025|16|6.3|OLED|120|12|128–256 GB|n|Tensor G5|Google|4970|30|48|10.5|204",
        "a9p" to "Oct 2023|13|11|LCD|90|4–8|64–128 GB|y|Snapdragon 695|Qualcomm|7040|15|8|5|480",
        "a8" to "Dec 2021|11|10.5|LCD|60|3–4|32–128 GB|y|Tiger T618|Unisoc|7040|15|8|5|508",
        "s9fe" to "Oct 2023|13|10.9|LCD|90|6–8|128–256 GB|y|Exynos 1380|Samsung|8000|45|8|12|523",
        "s9" to "Aug 2023|13|11|AMOLED|120|8–12|128–256 GB|y|Snapdragon 8 Gen 2|Qualcomm|8400|45|13|12|498",
        "s11u" to "Sep 2025|16|14.6|AMOLED|120|12–16|256 GB–1 TB|y|Dimensity 9400+|MediaTek|11600|45|13|12|692",
        "fold" to "Oct 2025|16|8|OLED|120|16|256 GB–1 TB|n|Tensor G5|Google|5015|30|48|10|258",
        "m10" to "May 2022|12|10.6|LCD|60|4–6|64–128 GB|y|Snapdragon 680|Qualcomm|7500|20|8|8|465",
        "air" to "Jul 2022|12|10.36|LCD|60|4–6|64–128 GB|y|Snapdragon 680|Qualcomm|7100|18|8|5|440",
        "hp9" to "Jan 2024|13|12.1|LCD|120|8–12|128–256 GB|n|Snapdragon 6 Gen 1|Qualcomm|8300|35|13|8|555",
        "op2" to "Jul 2024|14|12.1|LCD|144|8–12|128–256 GB|n|Snapdragon 8 Gen 3|Qualcomm|9510|67|13|8|584",
        "mi6" to "Apr 2023|13|11|LCD|144|6–8|128–256 GB|n|Snapdragon 870|Qualcomm|8840|33|13|8|490",
        "a9" to "Oct 2023|13|8.7|LCD|60|4–8|64–128 GB|y|Helio G99|MediaTek|5100|15|8|2|332"
    )

    fun of(id: String): Spec? = ROWS[id]?.let { Spec(it) }
}
