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
	parsed, err := core.LoadConfig("json", strings.NewReader(config))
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

// nexusStats reads the byte totals of the "proxy" outbound since the core started. It returns 0 when there
// is no running core to read from.
//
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
	// A counter appears with the first connection that uses it, so a missing one means no traffic yet.
	total := func(direction string) C.longlong {
		if counter := manager.GetCounter("outbound>>>proxy>>>traffic>>>" + direction); counter != nil {
			return C.longlong(counter.Value())
		}
		return 0
	}
	*uplink = total("uplink")
	*downlink = total("downlink")
	return 1
}

//export nexusVersion
func nexusVersion() *C.char {
	return C.CString("26.12.22")
}

func main() {}
