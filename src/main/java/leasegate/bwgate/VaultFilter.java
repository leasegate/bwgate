package leasegate.bwgate;

/// One filter of the left column: the search key and value it writes (`f` and `Work`), and its label.
/// `key` null is "All items", which clears the column's filters.
record VaultFilter(String key, String value, String label) {}
