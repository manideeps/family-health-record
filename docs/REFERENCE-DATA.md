# Reference data provenance

WHO Child Growth Standards LMS data are imported from the official WHO expanded spreadsheets, retrieved 2026-09-16. `app/src/main/assets/who/sources.json` records every source URL, coordinate type, SHA-256, and row count. The original spreadsheets are not included in this repository; download them from the URLs in `sources.json`. `tools/import_who_tables.py` regenerates CSV assets without changing the published LMS values.

Bundled: girls and boys, weight-for-age, length/height-for-age, head-circumference-for-age, BMI-for-age, weight-for-length and weight-for-height. Age tables use days, length/height tables use centimetres. The UI currently plots weight, length/height and head circumference. BMI and weight-for-length/height tables are available to the calculation layer but do not yet have separate UI charts.

The calculation layer uses the published LMS formula, with a logarithmic branch at L=0. It does not extrapolate beyond reference coordinates. Unit tests compare median and ±2-SD values to three independent published rows in every table. References alone do not classify or diagnose a child. The child must have a recorded DOB and sex to choose the appropriate table. Length/height posture override and WHO extreme-tail adjustment are not yet exposed; displayed percentile uses the LMS z-score directly.

Sources:
- https://www.who.int/tools/child-growth-standards/standards/weight-for-age
- https://www.who.int/tools/child-growth-standards/standards/length-height-for-age
- https://www.who.int/toolkits/child-growth-standards/standards/head-circumference-for-age
- https://www.who.int/toolkits/child-growth-standards/standards/weight-for-length-height
- https://www.who.int/toolkits/child-growth-standards/standards/body-mass-index-for-age-bmi-for-age

The IAP appendix in the supplied spec remains a proposed seed requiring current schedule verification and individual card reconciliation. The app must not present invented due dates as a verified schedule.
