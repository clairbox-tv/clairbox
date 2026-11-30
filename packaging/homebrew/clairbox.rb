# Homebrew formula for the clairbox command line (macOS and Linux).
# Lives in the tap repository clairbox-tv/homebrew-tap as Formula/clairbox.rb:
#   brew install clairbox-tv/tap/clairbox
# Update url and sha256 from SHA256SUMS.txt of each release (docs/RELEASE.md).
class Clairbox < Formula
  desc "Remove home-screen ads and bloat from Android TV, Google TV and Fire TV boxes, reversibly"
  homepage "https://github.com/clairbox-tv/clairbox"
  version "1.0.0"
  license "MIT"

  on_macos do
    on_arm do
      url "https://github.com/clairbox-tv/clairbox/releases/download/v1.0.0/clairbox-cli-v1.0.0-osx-arm64.tar.gz"
      sha256 "dc0b7c79982b0e705b476747fc98739584e34aaa9c7e16110a0c9345c6ea3006"
    end
    on_intel do
      url "https://github.com/clairbox-tv/clairbox/releases/download/v1.0.0/clairbox-cli-v1.0.0-osx-x64.tar.gz"
      sha256 "3116a3e2a013708ffa0dd9655d6aaeb4ebad3fe7d9c9a864f783aab0798004db"
    end
  end

  on_linux do
    on_intel do
      url "https://github.com/clairbox-tv/clairbox/releases/download/v1.0.0/clairbox-cli-v1.0.0-linux-x64.tar.gz"
      sha256 "90b4a23ea4f7c10952b02f5209ede421a1202dbd67584c9ab2b40da53717d1b8"
    end
  end

  def install
    bin.install "clairbox"
  end

  test do
    assert_match "clairbox", shell_output("#{bin}/clairbox --version")
  end
end
