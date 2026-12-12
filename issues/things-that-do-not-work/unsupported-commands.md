# Unsupported model creation, form submission, Sites translation jobs, and Cloud Manager commands

**Status:** does not work (hidden from `--help`, exit 1)
**Affects:** `models create`, `forms submit`, `translation projects/jobs/submit`, `cloudmgr programs/pipelines/execute` — all AEM versions
**Why:** they were placeholders that printed "not fully implemented" and exited 0. Creating a model needs the
full form-builder node structure; form submission depends on each form's submit action; translation needs a
project + provider flow; Cloud Manager is a separate Adobe API that needs IMS credentials and a real program.
**Symptoms:** the command prints why it is unsupported and exits 1.
**Workaround:** create models in Tools > Assets > Content Fragment Models or deploy them in a package; submit
through the rendered form; use Sites > Projects for translation; use `aio cloudmanager` for Cloud Manager.
