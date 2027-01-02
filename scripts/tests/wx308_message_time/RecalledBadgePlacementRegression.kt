package dev.yoo.hooks.items.yooextra

fun main() {
    val incomingSide = RecalledBadgePlacement.place(500, 160, 80, 40, 180, 60, 70, 18, 4, false)
    check(incomingSide == RecalledBadgeBounds(264, 82, 70, 18, false))

    val incomingBelow = RecalledBadgePlacement.place(320, 120, 80, 40, 180, 60, 70, 18, 4, false)
    check(incomingBelow == RecalledBadgeBounds(190, 102, 70, 18, true))

    val outgoingLeft = RecalledBadgePlacement.place(500, 160, 210, 40, 180, 60, 70, 18, 4, true)
    check(outgoingLeft == RecalledBadgeBounds(136, 82, 70, 18, false))

    val outgoingLeftWithTime = RecalledBadgePlacement.place(
        500, 180, 210, 40, 180, 60, 70, 18, 4, true, belowAnchorBottom = 125
    )
    check(outgoingLeftWithTime == RecalledBadgeBounds(136, 82, 70, 18, false))

    val clippedToRow = RecalledBadgePlacement.place(300, 90, 280, 40, 80, 60, 420, 28, 4, true)
    check(clippedToRow == RecalledBadgeBounds(0, 62, 300, 28, false))

    check(RecalledBadgePlacement.place(0, 90, 10, 10, 30, 30, 50, 18, 4, false) == null)
    check(RecalledBadgePlacement.place(300, 90, 10, 10, 0, 30, 50, 18, 4, false) == null)
    println("Recalled row badge placement cases: 7")
}
