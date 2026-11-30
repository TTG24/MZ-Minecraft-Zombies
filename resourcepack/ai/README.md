# AI-made power-up pickup sounds

The `mz:powerup_grab_<type>` sounds in the pack were made with Stable Audio Open 1.0 (diffusers `StableAudioPipeline`,
fp16, 150 steps). Take *n* of a job uses seed *n*, so a take can be made again. The result should match on the same
setup, but different GPUs or library versions can change it.

| File | What it is |
|---|---|
| `powerup_grab_jobs.json` | First batch: 3 takes per power-up |
| `powerup_grab_jobs_2.json` | Second batch: carpenter (hammer on wood), max ammo (reload), more nuke takes, whooshes |
| `powerup_grab_jobs_3.json` | Third batch: ghostly fire for Fire Sale |
| `prepare_takes.py` | Makes takes game-ready: mono, trimmed, faded, light grit, levelled to the same loudness |
| `finish_takes.py` | Second-pass edits: `tame` (tone a take down), `layer` (a whoosh swelling into a take) |

The generators (`sao_batch.py`) and the Python environments live outside the repo, in `%LOCALAPPDATA%\mz-audio-ai\`.

## The takes in the pack

| Sound | Take | Made with |
|---|---|---|
| `powerup_grab_insta_kill` | `insta_kill` take 1, first batch | `prepare_takes.py` |
| `powerup_grab_max_ammo` | `max_ammo` take 1, second batch | `prepare_takes.py` |
| `powerup_grab_double_points` | `double_points` take 0 (first batch) with `whoosh` take 0 (second batch) | `finish_takes.py layer <dp_0> <whoosh_0> <out> 0.3 0.25` |
| `powerup_grab_nuke` | `nuke` take 7, second batch | `prepare_takes.py` |
| `powerup_grab_carpenter` | `carpenter` take 3, second batch | `prepare_takes.py` |
| `powerup_grab_fire_sale` | `fire_sale_ghost_bell` take 2, third batch | `prepare_takes.py` |

`prepare_takes.py` ran with its defaults (`--grit 0.25 --dark 9000`).

## Extraction sounds

`mz:extract_start`, `mz:extract_music`, `mz:extract_success` and `mz:extract_fail` come from `extraction_jobs.json` and
`extraction_jobs_2.json`, finished with `finish_extraction.py <takes 1> <takes 2> <sounds dir>` (which takes it uses is
written at its top).
