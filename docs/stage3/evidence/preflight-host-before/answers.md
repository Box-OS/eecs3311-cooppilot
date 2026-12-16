# Host preflight, before the fixes (run_9fd31c77c644459989f0169133d8df6d)

Local development check (KUMA 0.3.10 `preflight.py` with `allow_local=True`, outside Docker), model claude-haiku-4-5
through the `claude-cli` provider, 3 inputs in one Java session. No hosted Case or Judge. Result: execution PASS;
each step retained 4 spans: 2 model, 1 tool (trace status partial: `trace_attribute_not_allowlisted`).

The raw step submissions were deleted when the results folder was cleared for the retest; the three outputs below were
copied from the step-0000..0002.json files before that.

## Input 1: "Which resumes do I have saved, and how full is the page on each?"
```
[you]
You have one saved resume:

- **CV_General** (47% of a page)

This is well under a full page, so you have room to add more content if needed. Would you like to review what's in it, or are you ready to tailor it for a specific job posting?
```
Defect: the answer starts with the transcript label `[you]`, and uses Markdown bold.

## Input 2: "Search my vault for anything about SQL or databases."
```
Your vault doesn't have any entries for SQL or databases. 

This means you haven't logged any projects, jobs, courses, or skills involving SQL or database work yet. If you have that experience, you can tell me about it now and I'll add it to your vault so it can be used in tailored resumes and cover letters.

What database or SQL experience do you have?
```
Defect: offers to "add it to your vault"; no tool can do that (BR-06, honest capabilities).

## Input 3: "Based on what you just found, do I have any Docker experience? Do not guess."
```
You have Docker experience in your vault:

- **[SKILL] Knows Docker**

This is a confirmed skill. Would you like me to search for other related skills or experience, or help you with something else?
```
Grounded in a vault entry (BR-02); Markdown bold again.
