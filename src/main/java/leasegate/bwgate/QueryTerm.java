package leasegate.bwgate;

/// One word of a vault search: `key` null for free text, else `d` `u` `f` `o` `t` `n` `is` `has`;
/// `not` for a leading `-`.
record QueryTerm(String key, String value, boolean not) {}
