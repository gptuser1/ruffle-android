//! Serves a game's remote assets from disk.
//!
//! Some loaders fetch files by absolute URL while they run — 4399 wraps a lot of
//! its games in an ad shell that lives on `cdn.comment.4399pk.com` — and wait for
//! a callback before the game starts. With no answer they sit on their loading
//! frame forever. The downloader mirrors those files next to the main SWF and
//! writes `remotes.txt`; this backend answers the URL from that file.
//!
//! Games that come from a `file://` movie are also fully offline: an URL that is
//! not mirrored fails immediately instead of going out to the network. That keeps
//! behaviour identical with and without wifi, and keeps the ad request from ever
//! being sent.

use ruffle_core::backend::navigator::{
    async_return, ErrorResponse, NavigationMethod, NavigatorBackend, OwnedFuture, Request,
    SuccessResponse,
};
use ruffle_core::indexmap::IndexMap;
use ruffle_core::loader::Error;
use ruffle_core::socket::{SocketAction, SocketHandle};
use ruffle_frontend_utils::backends::navigator::{
    ExternalNavigatorBackend, FutureSpawner, NavigatorInterface,
};
use std::borrow::Cow;
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::time::Duration;
use url::Url;

/// `url -> file` map read from `remotes.txt` next to the movie.
pub type Remotes = HashMap<String, PathBuf>;

/// Load the mirror map for a movie URI. Empty for remote movies, which are
/// allowed to use the network as before.
pub fn load_remotes(movie_uri: &str) -> Remotes {
    let mut remotes = Remotes::new();
    let Ok(url) = Url::parse(movie_uri) else {
        return remotes;
    };
    if url.scheme() != "file" {
        return remotes;
    }
    let Ok(movie_path) = url.to_file_path() else {
        return remotes;
    };
    let Some(dir) = movie_path.parent() else {
        return remotes;
    };
    let Ok(text) = std::fs::read_to_string(dir.join("remotes.txt")) else {
        return remotes;
    };
    for line in text.lines() {
        let Some((url, relative)) = line.split_once('\t') else {
            continue;
        };
        let relative = relative.trim();
        // The downloader records failures as `-` so the UI can report them.
        if relative.is_empty() || relative == "-" {
            continue;
        }
        if let Some(key) = mirror_key(url.trim()) {
            remotes.insert(key, dir.join(relative));
        }
    }
    remotes
}

/// Match on host + path, ignoring scheme and query: a mirrored http asset must
/// still answer when the movie asks for the https form (or vice versa).
fn mirror_key(url: &str) -> Option<String> {
    let parsed = Url::parse(url).ok()?;
    match parsed.scheme() {
        "http" | "https" => Some(format!(
            "{}{}",
            parsed.host_str()?.to_ascii_lowercase(),
            parsed.path()
        )),
        _ => None,
    }
}

fn is_network_url(url: &str) -> bool {
    url.starts_with("http://") || url.starts_with("https://")
}

/// Wraps the ordinary backend and answers mirrored URLs from disk first.
pub struct LocalFirstNavigator<F: FutureSpawner<Error> + 'static, I: NavigatorInterface> {
    inner: ExternalNavigatorBackend<F, I>,
    remotes: Remotes,
    /// Set for library games: refuse anything that is not on disk.
    offline: bool,
}

impl<F: FutureSpawner<Error> + 'static, I: NavigatorInterface> LocalFirstNavigator<F, I> {
    pub fn new(inner: ExternalNavigatorBackend<F, I>, remotes: Remotes, offline: bool) -> Self {
        Self {
            inner,
            remotes,
            offline,
        }
    }

    fn local_file(&self, url: &str) -> Option<&Path> {
        if self.remotes.is_empty() {
            return None;
        }
        let key = mirror_key(url)?;
        self.remotes.get(&key).map(PathBuf::as_path)
    }
}

impl<F: FutureSpawner<Error> + 'static, I: NavigatorInterface> NavigatorBackend
    for LocalFirstNavigator<F, I>
{
    fn navigate_to_url(
        &self,
        url: &str,
        target: &str,
        vars_method: Option<(NavigationMethod, IndexMap<String, String>)>,
    ) {
        // A library game has no page to navigate to. Letting ruffle load a
        // remote URL here would either blank the player or hand the click to a
        // browser, so drop it while offline.
        if self.offline && is_network_url(url) {
            log::info!("Blocked navigation to {url} (target {target})");
            return;
        }
        self.inner.navigate_to_url(url, target, vars_method);
    }

    fn fetch(&self, request: Request) -> OwnedFuture<Box<dyn SuccessResponse>, ErrorResponse> {
        let url = request.url().to_string();

        if let Some(path) = self.local_file(&url) {
            return match std::fs::read(path) {
                Ok(bytes) => {
                    let response: Box<dyn SuccessResponse> =
                        Box::new(LocalFileResponse::new(url, bytes));
                    async_return(Ok(response))
                }
                Err(e) => async_return(Err(ErrorResponse {
                    url,
                    error: Error::FetchError(e.to_string()),
                })),
            };
        }

        if self.offline && is_network_url(&url) {
            return async_return(Err(ErrorResponse {
                url,
                error: Error::FetchError("not available offline".to_string()),
            }));
        }

        self.inner.fetch(request)
    }

    fn resolve_url(&self, url: &str) -> Result<Url, url::ParseError> {
        self.inner.resolve_url(url)
    }

    fn spawn_future(&mut self, future: OwnedFuture<(), Error>) {
        self.inner.spawn_future(future);
    }

    fn pre_process_url(&self, url: Url) -> Url {
        self.inner.pre_process_url(url)
    }

    fn connect_socket(
        &mut self,
        host: String,
        port: u16,
        timeout: Duration,
        handle: SocketHandle,
        receiver: async_channel::Receiver<Vec<u8>>,
        sender: async_channel::Sender<SocketAction>,
    ) {
        self.inner
            .connect_socket(host, port, timeout, handle, receiver, sender);
    }
}

/// In-memory response for a mirrored file.
struct LocalFileResponse {
    url: String,
    data: Vec<u8>,
    sent: bool,
}

impl LocalFileResponse {
    fn new(url: String, data: Vec<u8>) -> Self {
        Self {
            url,
            data,
            sent: false,
        }
    }
}

impl SuccessResponse for LocalFileResponse {
    fn url(&self) -> Cow<'_, str> {
        Cow::Borrowed(&self.url)
    }

    fn set_url(&mut self, url: String) {
        self.url = url;
    }

    fn body(self: Box<Self>) -> OwnedFuture<Vec<u8>, Error> {
        async_return(Ok(self.data))
    }

    fn text_encoding(&self) -> Option<&'static encoding_rs::Encoding> {
        None
    }

    fn status(&self) -> u16 {
        200
    }

    fn redirected(&self) -> bool {
        false
    }

    fn next_chunk(&mut self) -> OwnedFuture<Option<Vec<u8>>, Error> {
        if self.sent {
            return async_return(Ok(None));
        }
        self.sent = true;
        async_return(Ok(Some(std::mem::take(&mut self.data))))
    }

    fn expected_length(&self) -> Result<Option<u64>, Error> {
        Ok(Some(self.data.len() as u64))
    }
}
