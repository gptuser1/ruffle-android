use ruffle_frontend_utils::backends::navigator::NavigatorInterface;
use std::fs::File;
use std::path::Path;
use url::Url;

#[derive(Clone)]
pub struct AndroidNavigatorInterface {
    /// Whether a movie may send the user out to a web page.
    ///
    /// Off by default: a game that draws a "官网" or ad button would otherwise
    /// background the player, and coming back from that trip is where the old
    /// build panicked. The setting screen can turn it back on.
    allow_external: bool,
}

impl AndroidNavigatorInterface {
    pub fn new(allow_external: bool) -> Self {
        Self { allow_external }
    }
}

impl NavigatorInterface for AndroidNavigatorInterface {
    fn navigate_to_website(&self, url: Url) {
        if !self.allow_external {
            log::info!("Blocked external link: {url}");
            return;
        }
        let _ = webbrowser::open(url.as_ref());
    }

    async fn open_file(&self, path: &Path) -> std::io::Result<File> {
        File::open(path)
    }

    async fn confirm_socket(&self, _host: &str, _port: u16) -> bool {
        true
    }
}
