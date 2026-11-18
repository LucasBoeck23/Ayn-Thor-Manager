(function (root) {
  function createThorConnection(options) {
    var attempt = root.ThorAppReceiver.attempt;
    var current = null;
    var workingHost = null;
    var hostIndex = 0;
    var lastMessageAt = 0;

    function gatewayAddress() {
      return attempt(function () { return root.webapis.network.getGateway(); }, null);
    }

    function savedHost() {
      return attempt(function () { return root.localStorage.getItem(options.storageKey); }, null);
    }

    function rememberHost(host) {
      attempt(function () { root.localStorage.setItem(options.storageKey, host); });
    }

    function nextHost() {
      if (workingHost) {
        return workingHost;
      }
      var hosts = root.ThorAppReceiver.candidateHosts(gatewayAddress(), savedHost());
      if (hosts.length === 0) {
        return null;
      }
      var host = hosts[hostIndex % hosts.length];
      hostIndex += 1;
      return host;
    }

    function scheduleReconnect() {
      setTimeout(connect, options.reconnectDelayMs);
    }

    function connect() {
      var host = nextHost();
      if (!host) {
        options.onNoHost();
        scheduleReconnect();
        return;
      }
      options.onSearching(host);
      var socket;
      try {
        socket = new WebSocket('ws://' + host + ':' + options.port + options.path);
      } catch (error) {
        scheduleReconnect();
        return;
      }
      watch(socket, host);
    }

    function watch(socket, host) {
      socket.binaryType = 'arraybuffer';
      current = socket;
      var opened = false;
      var connectTimer = setTimeout(function () {
        workingHost = null;
        abandon(socket);
      }, options.connectTimeoutMs);
      socket.onopen = function () {
        clearTimeout(connectTimer);
        lastMessageAt = performance.now();
        opened = true;
        workingHost = host;
        rememberHost(host);
        options.onOpen(host);
      };
      socket.onmessage = function (event) {
        lastMessageAt = performance.now();
        options.onBinary(event.data);
      };
      socket.onclose = function () {
        clearTimeout(connectTimer);
        if (!opened) {
          workingHost = null;
        }
        if (current === socket) {
          current = null;
          scheduleReconnect();
        }
      };
      socket.onerror = function () {
        socket.close();
      };
    }

    function abandon(socket) {
      socket.onopen = null;
      socket.onmessage = null;
      socket.onclose = null;
      socket.onerror = null;
      try {
        socket.close();
      } catch (error) {
        options.onCloseError(error);
      }
      if (current === socket) {
        current = null;
        options.onAbandoned();
        scheduleReconnect();
      }
    }

    function isOpen() {
      return current !== null && current.readyState === WebSocket.OPEN;
    }

    return {
      start: connect,
      isOpen: isOpen,
      isSilent: function (now, limitMs) {
        return isOpen() && now - lastMessageAt > limitMs;
      },
      sendIfOpen: function (text) {
        if (!isOpen()) {
          return false;
        }
        current.send(text);
        return true;
      },
      abandon: function () {
        abandon(current);
      },
      closeCurrent: function () {
        if (!current) {
          return false;
        }
        current.close();
        return true;
      }
    };
  }

  root.ThorConnection = { create: createThorConnection };
})(typeof self !== 'undefined' ? self : this);
