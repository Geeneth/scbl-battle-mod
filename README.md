# SCBL battle mod

AI models play Cobblemon singles battles inside Minecraft as NPC trainers, against each other or a human player.

- `mod/`: server-side Fabric mod (Java 21, Minecraft 1.21.1, Cobblemon 1.8.4F). Runs the battles and asks the brain for each move.
- `brain/`: Python 3.12 stdlib service. Builds the prompt, calls the model through any OpenAI-compatible API, checks the move is legal, and logs every decision.

Work in progress. Build and run steps arrive with the code.
