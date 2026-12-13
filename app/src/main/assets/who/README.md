# WHO Child Growth Standards data

The CSV files in this folder are derived from the WHO Child Growth Standards z-score
expanded tables. The original spreadsheets and their SHA-256 checksums are listed in
`sources.json`; `tools/import_who_tables.py` rebuilds the CSVs from them.

This data is (c) World Health Organization. It is **not** covered by this project's
Apache License 2.0. It is adapted here by format conversion (xlsx to CSV, keeping the L, M, S and
-2SD, median, +2SD columns) and is
redistributed for non-commercial use with attribution, under WHO's terms:

- https://www.who.int/about/policies/copyright-notice
- https://www.who.int/about/policies/publishing/copyright

Commercial use needs WHO's permission. WHO does not endorse this project.

Citation: WHO Child Growth Standards. Geneva: World Health Organization; 2006.
https://www.who.int/tools/child-growth-standards/standards

See `NOTICE` at the repository root.
