//go:build tools

// 讓 go.mod 記住 gomobile 的版本（scripts/build-tailnet.sh 用）
package tailnet

import (
	_ "golang.org/x/mobile/bind"
	_ "golang.org/x/mobile/cmd/gobind"
	_ "golang.org/x/mobile/cmd/gomobile"
)
