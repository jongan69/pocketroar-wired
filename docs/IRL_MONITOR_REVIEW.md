# IRL monitoring review

Reviewed at source b2dda16. This is a local monitor improvement, not a new broadcast service or a viewer-playback claim.

| Public Streamlabs Mobile capability | PocketRoar approach |
| --- | --- |
| Chat and activity | Existing portrait Kick chat dock and fixed small preview. No viewer/event data inferred. |
| Disconnect protection and external cameras | Existing compositor slate, USB recovery, explicitly opt-in phone fallback. Preserve capture identity and audio preference. |
| Health and dropped data | Compact sender monitor: elapsed time since ingest acceptance, current sampled upload, video/audio packet-drop counts, routing preference or explicit mute. Detailed sender statistics remain one tap away, alongside existing device network, battery and thermal status. |
| Rapid BRB/privacy scene | Defer until an intentional non-destructive compositor scene exists. Disconnect slate is not BRB; invoking it retires camera and starts recovery timeout. Do not claim privacy when other video paths are untested. |
| Viewer counts, events, network bonding and overlays | Defer. No unauthenticated count, no paid relay, cloud multistream, asset copying or extra network load. |

The measured upload is unavailable before an actual nonnegative callback and after five seconds without valid monotonic telemetry. Active timer is ingest-connected duration and not public playback time. Video and audio values are sender packet-drop counters, not displayed video frame drops. RootEncoder 2.8.2 exposes preference acceptance, not the actual AudioRecord routed device; the monitor deliberately says **preferred**, Android default, muted or unknown. Existing audio behavior is unchanged. Compact labels use the existing fixed two-line monitor; tap expands the full requested encoder rate, queue, packet counters and frame cap. Existing service and UI polling cadence is unchanged.

References consulted: [Streamlabs mobile](https://streamlabs.com/mobile-app), [IRL streaming](https://streamlabs.com/use-cases/irl-streams), [Editor Mode](https://support.streamlabs.com/hc/en-us/articles/4413184057371-How-to-Use-the-Editor-Mode-in-Streamlabs-Mobile-App). No proprietary code/UI/assets incorporated.

Physical qualification remains: eligible Moto private receiver, check first live sample and stale telemetry after interrupted reporting, confirm no preview resize/chat regression and visible audio preference updates across USB disconnect/reconnect. No live credentials or public broadcast required.

## Reconnect/activity history

The existing Session diagnostics dialog now includes the latest twelve exact local stream events, with elapsed times and a count of earlier events omitted. It distinguishes ingest accepted, first outgoing video packets, reconnect slate actually submitted, USB or rear-phone frames submitted, rear camera released, and selected failure/stop categories. The event vocabulary is fixed, not derived from raw exception messages, camera identifiers, or destinations. It is maintained only in process-local per-attempt memory, retains the last attempt on stop, is replaced by a new attempt, and never writes a file or sends network telemetry. Continuous polling does not add duplicate events or regenerate the event text. The history records local sender milestones, not viewer playback, actual audio routing or a provider receipt.
