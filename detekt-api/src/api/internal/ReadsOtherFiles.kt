package dev.detekt.api.internal

/** Marks a rule that reads source code outside the visited file. Its findings never come from the result cache. */
interface ReadsOtherFiles
