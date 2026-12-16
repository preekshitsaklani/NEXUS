package dev.nexus.spike

/**
 * The fixed prompt set from Plan 1B section 9, so every device and every model sees identical input.
 * Text only: the "image description" prompt of the protocol is skipped in this spike.
 * Do not edit these between runs you intend to compare; change `SET_VERSION` if you must.
 */
const val SET_VERSION = "v1"

data class BenchPrompt(val id: String, val text: String)

private val TOOLS = """
You can call exactly one tool by replying with ONLY a JSON object and nothing else.
Tools:
  set_reminder(text: string, when_iso: string)
  create_event(title: string, start_iso: string, end_iso: string)
Reply format: {"tool": "<name>", "args": {...}}
Today is 2026-12-16 (Wednesday), local time zone Asia/Kolkata.
""".trimIndent()

/** A fixed passage of roughly 600 words (about 800 tokens) used by the summarization prompt. */
private val PASSAGE = """
Lighthouses began as simple fires. Along the Mediterranean, sailors relied on bonfires lit on headlands, and the most famous early structure, the tower at Alexandria, combined a tall stone shaft with a burning flame near its top and a polished reflector to push the light outward. For centuries afterwards the technology changed slowly. Coal and wood fires gave way to oil lamps, and the main challenge was always the same: how to make a small light visible from as far away as possible, through rain, haze and darkness, without burning through fuel faster than a keeper could carry it up the stairs.

The decisive improvement came in the early nineteenth century with the Fresnel lens. Augustin-Jean Fresnel realised that the bulk of a conventional lens, which is mostly glass that does nothing but hold the surface in the right shape, could be removed by building the lens from concentric rings, each cut at a precise angle. The result was a lens that gathered far more of a lamp's light and bent it into a narrow horizontal beam, yet weighed a fraction of a solid lens of the same power. Lenses were classified by size into orders, from the first order, taller than a person, to the sixth order for small harbour lights. A first order lens could be seen from more than twenty miles away on a clear night.

A lens alone does not make a signal, because a steady beam looks like any other lamp on the horizon. To let sailors identify the light they were seeing, engineers gave each lighthouse its own pattern, called a characteristic. Some lights flash once every ten seconds, some show two quick flashes and a pause, and some alternate colours. The pattern was produced either by rotating the lens assembly on a bed of liquid mercury, which let a multi ton machine turn with almost no friction, or by placing shutters in front of a fixed light. Charts and pilot books listed the characteristic of every light, so a navigator could count seconds with a watch and confirm exactly where the ship was.

Behind each light was a human routine. Keepers trimmed wicks, polished brass, cleaned the lens with soft cloths to avoid scratching it, and wound the clockwork that kept the lens turning. Logbooks recorded the weather, passing vessels and any fault, however small. Remote stations were lonely, and families often lived at the base of the tower. Supplies arrived by boat when the sea allowed, and a long storm could leave a station waiting for weeks. The work was repetitive but never trivial, since a light that failed on a stormy night could mean a wreck.

Electricity changed the job in the twentieth century. Electric lamps replaced oil, and automatic bulb changers swapped in a spare when a filament failed. Photocells switched the light on at dusk without anyone touching it, and remote monitoring let a central office watch hundreds of stations at once. By the end of the century nearly every lighthouse in many countries had been automated, and the keepers who once lived in them had moved ashore. Satellite navigation arrived at the same time and gave ships a position accurate to a few metres anywhere in the world, which led some to predict the end of the lighthouse altogether.

That did not happen. Satellite signals can be jammed, spoofed or simply lost, and electronic instruments fail, so mariners are still trained to navigate by the old methods and many authorities keep their lights burning as a backup. Many towers have also found a second life as museums, guest houses and landmarks, valued as much for their history as for their beams. Their design shows a recurring engineering lesson: a good solution to a hard problem, such as the Fresnel lens, can stay in service for two centuries because it is simple, robust and easy to maintain.
""".trimIndent()

val BENCH_PROMPTS: List<BenchPrompt> = listOf(
    BenchPrompt("short_q1", "What is the capital of Australia, and what is it best known for?"),
    BenchPrompt("short_q2", "Explain in two sentences why the sky is blue."),
    BenchPrompt(
        "long_q",
        "I am planning a four day trip to a mountain town with my parents, who are in their " +
            "sixties and do not like long hikes. We want quiet mornings, good local food and one " +
            "easy scenic outing per day. Suggest a day by day plan, explain what to pack, and " +
            "mention two things that could go wrong with the weather and how to handle them.",
    ),
    BenchPrompt("summarize_800", "Summarize the following text in five bullet points.\n\n$PASSAGE"),
    BenchPrompt(
        "structured_json",
        "Return ONLY a JSON object with keys \"title\" (string), \"tags\" (array of exactly 3 " +
            "strings) and \"summary\" (one sentence) for this note: 'Saved a reel about making " +
            "sourdough starter at home using rye flour and a warm spot near the stove; feed it " +
            "twice a day for a week.'",
    ),
    BenchPrompt("tool_call_1", "$TOOLS\n\nUser: Remind me to call Mom tomorrow at 6 pm."),
    BenchPrompt(
        "tool_call_2",
        "$TOOLS\n\nUser: Put a dentist appointment on my calendar for Friday from 4 pm to 5 pm.",
    ),
    BenchPrompt("list_q", "List three differences between TCP and UDP, one line each."),
    BenchPrompt(
        "rewrite",
        "Rewrite this message so it is polite and formal: 'hey, cant make it to the meeting, " +
            "something came up, send me the notes later ok'.",
    ),
    BenchPrompt(
        "story",
        "Write a story of about 150 words about a lighthouse keeper who finds a message in a bottle.",
    ),
)
