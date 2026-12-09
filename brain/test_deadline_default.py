"""MOD-32: the brain's default deadline equals the mod's (BrainClient.DEFAULT_DEADLINE_MS)."""
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import brain

java = open(os.path.join(os.path.dirname(__file__), "..", "mod", "src", "main", "java", "scbl", "bridge",
                         "BrainClient.java")).read()
mod_default = int(re.search(r"DEFAULT_DEADLINE_MS = (\d+);", java).group(1))
assert brain.DEFAULT_DEADLINE_MS == mod_default == 180000, (brain.DEFAULT_DEADLINE_MS, mod_default)

if __name__ == "__main__":
    print("ok")
