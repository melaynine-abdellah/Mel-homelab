# Command guides (no AI needed)

Each server has a list of the commands the owner is likely to need, each with what it does and its useful
options. The point is to keep Lezrag for what needs thinking.

- **On each server:** the guide is at `/root/COMMANDS.md`, and the viewer `cmds` is in `/usr/local/bin`.
  - `cmds` shows the whole guide.
  - `cmds <word>` shows only the entries that mention the word. If a section title matches, the whole section shows.
  - `cmds -l` lists the sections.
- **Files:**
  - `<server>.md` is the part specific to each server: `mel` (the host), `commercial-apps`, `back-dors`, `study-lab` and `lezrag`.
  - `common.md` holds the Linux basics, added at the end of every guide.
- **Format:** a section starts with `## `, and entries are separated by blank lines. An entry is a command line followed by its explanation, indented 4 spaces. Keep this format: `cmds` splits on blank lines.
- **After editing:** run `./deploy.sh` from the Mac. It rebuilds each guide and copies it, with `cmds`, over the `mel` SSH alias.
- **Addresses:** the guides here use placeholders (`HOST_IP`, `CT100_IP`, `CT200_IP`, `CT201_IP`, `CT202_IP`, `ROUTER_IP`, `LAN_SUBNET`). `deploy.sh` replaces them with the real addresses from `addresses.env`, a file next to it that git ignores (one `NAME=address` per line).
- **Language:** English, because Arabic doesn't display reliably in a terminal.
- **In Lezrag's chat:** the same commands can be typed as a chat message. A ready command runs without the AI (`jarvis/jarvis/direct.py`); see HANDOVER section 4.
