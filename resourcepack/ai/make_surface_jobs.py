import json
SURF = {
    "dirt": ["packed dirt", "a dry dirt path", "soft earth", "damp dirt"],
    "grass": ["grass", "a lawn of short grass", "thick grass and leaves", "wet grass"],
    "gravel": ["loose gravel", "crunchy gravel", "a gravel path", "small stones and gravel"],
    "sand": ["dry sand", "soft beach sand", "loose desert sand", "damp sand"],
    "snow": ["fresh snow", "crunchy packed snow", "deep powder snow", "icy crusted snow"],
    "wood": ["wooden floorboards", "an old creaky wooden floor", "a wooden deck", "hollow wooden planks"],
    "metal": ["a metal floor grate", "a steel plate floor", "a hollow metal walkway", "sheet metal"],
}
MOVE = {
    "player_walk": (0.4, "a single combat boot footstep on {s}, heel then sole, faint cloth rustle, one step only"),
    "player_sprint": (0.35, "a single hard running boot footstep on {s}, a quick firm impact and light gear rattle, one step only"),
    "player_crawl": (0.7, "a soldier crawling on their stomach over {s}, one elbow pulling forward, clothing dragging across {s}"),
}
jobs = []
for ev, (sec, tpl) in MOVE.items():
    for surf, words in SURF.items():
        jobs.append({"name": f"{ev}_{surf}", "seconds": sec, "takes": 6, "prompt": "x",
                     "prompts": [tpl.format(s=w) for w in words]})
json.dump(jobs, open("G:/mz-audio-ai/surface_jobs.json", "w"), indent=1)
print(len(jobs), "jobs")
