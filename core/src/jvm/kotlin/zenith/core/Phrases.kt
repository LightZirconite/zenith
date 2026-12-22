package zenith.core

/** Lists what the voice must have recorded, one "file name<tab>sentence" a line, for `scripts/voice.py`. */
fun main() {
    Speech.phrases.forEach { println("${Speech.clip(it)}\t$it") }
}
