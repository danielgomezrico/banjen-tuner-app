/// The random numbers of Kotlin's `Random(seed)`, so that a seed names the same case in the tests of both apps.
struct SeededRandom: RandomNumberGenerator {
    private var x: Int32
    private var y: Int32
    private var z: Int32 = 0
    private var w: Int32 = 0
    private var v: Int32
    private var addend: Int32

    init(seed: Int) {
        x = Int32(seed)
        y = x >> 31
        v = ~x
        addend = (x << 10) ^ Int32(bitPattern: UInt32(bitPattern: y) >> 4)
        for _ in 0 ..< 64 { _ = nextInt() }
    }

    // Marsaglia's xorwow
    mutating func nextInt() -> Int32 {
        var t = x
        t ^= Int32(bitPattern: UInt32(bitPattern: t) >> 2)
        x = y
        y = z
        z = w
        w = v
        t = t ^ (t << 1) ^ v ^ (v << 4)
        v = t
        addend &+= 362437
        return t &+ addend
    }

    private mutating func bits(_ count: Int) -> Int { Int(UInt64(UInt32(bitPattern: nextInt())) >> (32 - count)) }

    /// 0 or more, less than `end`.
    mutating func nextInt(_ end: Int) -> Int {
        if end & (end - 1) == 0 { return bits(end.trailingZeroBitCount) }
        while true {
            let drawn = Int(UInt32(bitPattern: nextInt()) >> 1)
            let rest = drawn % end
            if drawn - rest + end - 1 <= Int(Int32.max) { return rest }
        }
    }

    mutating func nextInt(_ from: Int, _ end: Int) -> Int { from + nextInt(end - from) }

    mutating func nextDouble() -> Double {
        let high = bits(26)
        return Double(high << 27 + bits(27)) / Double(1 << 53)
    }

    mutating func between(_ from: Double, _ to: Double) -> Double { from + nextDouble() * (to - from) }

    mutating func nextFloat() -> Float { Float(bits(24)) / Float(1 << 24) }

    mutating func nextBool() -> Bool { bits(1) != 0 }

    mutating func pick<T>(_ list: [T]) -> T { list[nextInt(list.count)] }

    mutating func next() -> UInt64 { UInt64(UInt32(bitPattern: nextInt())) << 32 | UInt64(UInt32(bitPattern: nextInt())) }
}

struct PropertyFailure: Error, CustomStringConvertible {
    let description: String
}

func require(_ condition: Bool, _ message: @autoclosure () -> String) throws {
    if !condition { throw PropertyFailure(description: message()) }
}

/// Runs `check` on many random cases. A failure names its seed: pass it as `only` to replay that case alone.
/// Mirrors Property.kt.
func property(runs: Int = 300, only: Int? = nil, _ check: (inout SeededRandom) throws -> Void) throws {
    for seed in only.map({ $0 ... $0 }) ?? 1 ... runs {
        var random = SeededRandom(seed: seed)
        do { try check(&random) } catch { throw PropertyFailure(description: "seed \(seed): \(error)") }
    }
}
