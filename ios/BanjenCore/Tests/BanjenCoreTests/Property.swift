struct SeededRandom: RandomNumberGenerator {
    private var state: UInt64

    init(seed: Int) { state = UInt64(seed) }

    // SplitMix64
    mutating func next() -> UInt64 {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }
}

struct PropertyFailure: Error, CustomStringConvertible {
    let description: String
}

func require(_ condition: Bool, _ message: @autoclosure () -> String) throws {
    if !condition { throw PropertyFailure(description: message()) }
}

/// Runs `check` on many random cases. A failure names its seed: pass it as `only` to replay that case alone.
func property(runs: Int, only: Int? = nil, _ check: (inout SeededRandom) throws -> Void) throws {
    for seed in only.map({ $0 ... $0 }) ?? 1 ... runs {
        var random = SeededRandom(seed: seed)
        do { try check(&random) } catch { throw PropertyFailure(description: "seed \(seed): \(error)") }
    }
}
