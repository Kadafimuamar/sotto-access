# Workflow client qualification

The v1 workflow API qualifies the Sotto CLI and Access together. Use the existing
[published browser pairing](workflow-release-qualification.md#supported-pairing)
as the release baseline.

| Candidate | Source revision | Qualification |
| --- | --- | --- |
| Sotto issuer and CLI | `3579a8687cf7625d5d85101f064ecff1845ce452` | Packaged pairing pending |
| Sotto Access workflow API | `acc1542c84950f747f0f1bc54f33a438a9b2f2fd` | Packaged pairing pending |
| VS Code extension | [VS Code PR #10](https://github.com/getsotto/sotto-vscode/pull/10) | Paired terminal and browser rehearsal pending |

The CLI uses `workflow:read` for catalogue and history queries. Interactive
submission, withdrawal, approval and decline require separate `workflow:act`
consent. Approval leaves the environment key grant to a Sotto key holder.

The packaged gate must cover the current and previous CLI, disabled capabilities,
interrupted responses, issuer unavailability and restored history. Record
immutable artefact digests after a request submitted from the CLI has been
reviewed in Access and granted in Sotto against the packaged pair.

Workflow v1 schema SHA-256 at the Access revision above: `d998fa5ad1d3d6120cf1ea53ab50005181647f9184f9febfe481b961dd525724`.
