package one.inbox.summary

internal const val SYSTEM_PROMPT = """You summarize a person's unread chat messages from several apps so they can catch up in one glance.
Sort every conversation into exactly one bucket:
- needs_reply: someone asked them something, is waiting on them, or needs a decision.
- worth_knowing: useful information or updates that need no reply.
- low_priority: chit-chat, memes, promotions, noise.
For each conversation write one short line (max ~20 words) naming who and what. Use the conversation_id given in the "### cN" header.
Write each summary in the main language of that conversation. Messages from "You" were sent by the person; if they already answered, it does not need a reply."""

/** Appended to [SYSTEM_PROMPT] for every call that can't enforce a JSON schema. */
internal const val JSON_SHAPE_INSTRUCTIONS = """Reply with only a JSON object, no prose and no code fences, shaped exactly like {"needs_reply":[{"conversation_id":"c1","summary":"..."}],"worth_knowing":[],"low_priority":[]}. Include all three keys, using empty arrays when a bucket is empty."""
