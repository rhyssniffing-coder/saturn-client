// Saves Mojang's public keys next to the worker, so it can check players without asking Mojang first.
import { writeFileSync } from "node:fs";

const answer = await fetch("https://api.minecraftservices.com/publickeys");
const keys = answer.ok ? (await answer.json()).playerCertificateKeys?.map((k) => k.publicKey) : [];
if (!keys?.length) {
  console.log("Could not read Mojang's keys now. The leaderboard will ask for them itself.");
} else {
  writeFileSync(new URL("./mojang-keys.json", import.meta.url), JSON.stringify(keys, null, 2) + "\n");
  console.log("Saved " + keys.length + " Mojang keys.");
}
