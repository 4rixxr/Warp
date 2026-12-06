use warp_core::pair::*;
const LINK: &str = "warp://pair?v=1&c=AEBA-GBAF-A2DS-SCJL&p=47800&h=192.168.1.5,10.0.0.2";
#[test] fn roundtrip() {
    let hosts = ["192.168.1.5", "8.8.8.8", "10.0.0.2"].map(String::from);
    assert_eq!(make_link(&hosts, 47800, &[1, 2, 3, 4, 5, 6, 7, 8, 9, 10]), LINK);
    assert_eq!(parse_link(LINK), Some(("192.168.1.5:47800,10.0.0.2:47800".into(), "AEBA-GBAF-A2DS-SCJL".into())));
}
#[test] fn rejects_bad_links() {
    for bad in ["https://x", &LINK.replace("v=1", "v=2"), &LINK.replace("10.0.0.2", "8.8.8.8"), &LINK.replace("10.0.0.2", "evil.com"),
        &LINK.replace("47800", "0"), &LINK.replace("47800", "99999"), &LINK.replace("AEBA", "0000"), &format!("{LINK}&h=10.0.0.3"), "warp://pair?v=1"] {
        assert_eq!(parse_link(bad), None, "{bad}");
    }
    assert!(is_local("172.20.10.1") && is_local("100.100.1.1") && !is_local("172.32.0.1") && !is_local("1.1.1.1"));
}
