// Package main is the NEXUS wrapper around Xray-core, built as libnexusxray.so inside the Xray source tree.
// It runs in its own Android process and serves at most one core instance.
package main

/*
#include <stdlib.h>
int nexusProtect(int fd);
*/
import "C"

import (
	"errors"
	"os"
	"strconv"
	"strings"
	"sync"
	"syscall"

	"github.com/xtls/xray-core/core"
	"github.com/xtls/xray-core/features/stats"
	"github.com/xtls/xray-core/infra/conf/serial"
	_ "github.com/xtls/xray-core/main/distro/all"
	"github.com/xtls/xray-core/transport/internet"
)

var (
	mu         sync.Mutex
	instance   *core.Instance
	registered bool
)

// protect keeps Xray's own sockets out of the VPN, so they cannot loop back into the tunnel.
func protect(network, address string, c syscall.RawConn) error {
	protected := false
	if err := c.Control(func(fd uintptr) { protected = C.nexusProtect(C.int(fd)) == 1 }); err != nil {
		return err
	}
	if !protected {
		return errors.New("socket could not be protected")
	}
	return nil
}

func start(config string, tunFd int) error {
	mu.Lock()
	defer mu.Unlock()
	if instance != nil {
		return errors.New("already running")
	}
	if !registered {
		if err := internet.RegisterDialerController(protect); err != nil {
			return err
		}
		registered = true
	}
	if err := os.Setenv("xray.tun.fd", strconv.Itoa(tunFd)); err != nil {
		return err
	}
	parsed, err := serial.LoadJSONConfig(strings.NewReader(config))
	if err != nil {
		return err
	}
	created, err := core.New(parsed)
	if err != nil {
		return err
	}
	if err := created.Start(); err != nil {
		created.Close()
		return err
	}
	instance = created
	return nil
}

// nexusStart returns nil on success, else a message the caller must free.
//
//export nexusStart
func nexusStart(config *C.char, tunFd C.int) *C.char {
	if err := start(C.GoString(config), int(tunFd)); err != nil {
		return C.CString(err.Error())
	}
	return nil
}

//export nexusStop
func nexusStop() {
	mu.Lock()
	defer mu.Unlock()
	if instance != nil {
		instance.Close()
		instance = nil
	}
}

//export nexusStats
func nexusStats(uplink, downlink *C.longlong) C.int {
	mu.Lock()
	defer mu.Unlock()
	if instance == nil {
		return 0
	}
	manager, ok := instance.GetFeature(stats.ManagerType()).(stats.Manager)
	if !ok {
		return 0
	}
	value := func(name string) C.longlong {
		if counter := manager.GetCounter(name); counter != nil {
			return C.longlong(counter.Value())
		}
		return 0
	}
	*uplink = value("outbound>>>proxy>>>traffic>>>uplink")
	*downlink = value("outbound>>>proxy>>>traffic>>>downlink")
	return 1
}

//export nexusVersion
func nexusVersion() *C.char {
	return C.CString(core.Version())
}

func main() {}
