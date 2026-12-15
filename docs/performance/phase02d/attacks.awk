# Input from jfr print --events jdk.ExecutionSample --stack-depth 64.
# Count the deepest detector frame per main-thread search sample.
function report() {
    if (!main || !search) return
    searches++
    if (method == "") return
    attacks++
    methods[method]++
    if (lower || upper) cases[method]++
    if (lower) lowercase++
    if (upper) uppercase++
    if (method == "matches") callers[caller]++
}
/^jdk.ExecutionSample / {
    report()
    main = search = lower = upper = 0
    method = caller = ""
}
/sampledThread = "main"/ {main = 1}
/com.chessengine.ai.ChessAI.search\(/ {search = 1}
/java.lang.Character.toLowerCase\(/ {lower = 1}
/java.lang.Character.isUpperCase\(/ {upper = 1}
/com.chessengine.rules.AttackDetector\./ {
    name = $1
    sub(/^.*AttackDetector\./, "", name)
    sub(/\(.*/, "", name)
    if (!method) method = name
    if (name == "isSquareAttacked") caller = $NF
}
END {
    report()
    print "search", searches, "attack", attacks, "toLowerCase", lowercase+0, "isUpperCase", uppercase+0
    for (m in methods) print m, methods[m], "with case conversion or classification", cases[m]+0
    for (line in callers) print "matches called at line", line, callers[line]
}
