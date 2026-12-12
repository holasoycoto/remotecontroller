local HttpServer = {}
HttpServer.__index = HttpServer

local function buildResponse(status, contentType, body)
    return string.format(
        'HTTP/1.1 %s\r\nContent-Type: %s\r\nContent-Length: %d\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n\r\n%s',
        status,
        contentType,
        #body,
        body
    )
end

local function parseRequest(buffer, maxRequestBytes)
    local headerEnd = buffer:find('\r\n\r\n', 1, true)
    if not headerEnd then
        return nil
    end

    local headerText = buffer:sub(1, headerEnd - 1)
    local requestLine = headerText:match('^([^\r\n]+)')
    local method, path
    if requestLine then
        method, path = requestLine:match('^(%S+)%s+(%S+)%s+HTTP/%d%.%d$')
    end
    if not method then
        return nil, 'bad request', '400 Bad Request'
    end

    local headers = {}
    for line in headerText:gmatch('[^\r\n]+') do
        local name, value = line:match('^([^:]+):%s*(.*)$')
        if name then
            headers[string.lower(name)] = value
        end
    end

    local contentLength = tonumber(headers['content-length'] or '0')
    if type(contentLength) ~= 'number'
        or contentLength ~= contentLength
        or contentLength < 0
        or contentLength > maxRequestBytes then
        return nil, 'request too large', '413 Payload Too Large'
    end

    local bodyStart = headerEnd + 4
    if #buffer < bodyStart + contentLength - 1 then
        return nil
    end

    return {
        method = method,
        path = path,
        headers = headers,
        body = buffer:sub(bodyStart, bodyStart + contentLength - 1)
    }
end

function HttpServer.new(socket, config, pageContents, handlers, onError)
    local listener, bindError = socket.bind('0.0.0.0', config.PORT)
    if not listener then
        return nil, bindError
    end

    local timeoutSet, timeoutError = listener:settimeout(0)
    if not timeoutSet then
        listener:close()
        return nil, timeoutError
    end

    return setmetatable({
        listener = listener,
        clients = {},
        config = config,
        pageContents = pageContents,
        handlers = handlers,
        onError = onError,
        acceptErrorReported = false
    }, HttpServer)
end

function HttpServer:respond(clientState, status, contentType, body)
    clientState.response = buildResponse(status, contentType, body)
    clientState.sentBytes = 0
end

function HttpServer:handleRequest(clientState, request)
    local path = request.path:match('^[^?]+')
    if request.method == 'GET' and path == '/' then
        self:respond(clientState, '200 OK', 'text/html; charset=utf-8', self.pageContents)
        return
    end

    local routeName = path:match('^/(%a+)$')
    local handler = routeName and self.handlers[routeName]
    if request.method ~= 'POST' or not handler then
        self:respond(clientState, '404 Not Found', 'text/plain; charset=utf-8', 'Not found')
        return
    end

    local status, body = handler(request.body, request.headers)
    self:respond(clientState, status, 'text/plain; charset=utf-8', body or '')
end

function HttpServer:flushResponse(clientState)
    local sent, sendError, partial = clientState.socket:send(
        clientState.response,
        clientState.sentBytes + 1,
        #clientState.response
    )
    if sent then
        clientState.sentBytes = sent
    elseif partial and partial > clientState.sentBytes then
        clientState.sentBytes = partial
    end

    if clientState.sentBytes >= #clientState.response then
        clientState.socket:close()
        return true
    end
    if sendError and sendError ~= 'timeout' then
        clientState.socket:close()
        return true
    end
    return false
end

function HttpServer:processClient(clientState, now)
    if clientState.response then
        if now - clientState.connectedAt > self.config.CLIENT_TIMEOUT_SECONDS then
            clientState.socket:close()
            return true
        end
        return self:flushResponse(clientState)
    end

    local received, receiveError, partial = clientState.socket:receive(4096)
    if received then
        clientState.buffer = clientState.buffer .. received
    end
    if partial and #partial > 0 then
        clientState.buffer = clientState.buffer .. partial
    end

    if #clientState.buffer > self.config.MAX_REQUEST_BYTES then
        self:respond(
            clientState,
            '413 Payload Too Large',
            'text/plain; charset=utf-8',
            'Request too large'
        )
        return self:flushResponse(clientState)
    end

    local request, parseError, parseStatus = parseRequest(
        clientState.buffer,
        self.config.MAX_REQUEST_BYTES
    )
    if request then
        self:handleRequest(clientState, request)
        return self:flushResponse(clientState)
    elseif parseError then
        self:respond(
            clientState,
            parseStatus,
            'text/plain; charset=utf-8',
            parseError
        )
        return self:flushResponse(clientState)
    end

    if receiveError == 'closed'
        or now - clientState.connectedAt > self.config.CLIENT_TIMEOUT_SECONDS then
        clientState.socket:close()
        return true
    end
    return false
end

function HttpServer:acceptClient()
    local client, acceptError = self.listener:accept()
    if not client then
        if acceptError and acceptError ~= 'timeout' and not self.acceptErrorReported then
            self.acceptErrorReported = true
            self.onError('Error aceptando una conexion: ' .. tostring(acceptError))
        end
        return
    end

    if #self.clients >= self.config.MAX_CLIENTS then
        client:close()
        return
    end

    client:settimeout(0)
    self.clients[#self.clients + 1] = {
        socket = client,
        buffer = '',
        connectedAt = os.clock()
    }
end

function HttpServer:update()
    self:acceptClient()
    local now = os.clock()
    for index = #self.clients, 1, -1 do
        if self:processClient(self.clients[index], now) then
            table.remove(self.clients, index)
        end
    end
end

function HttpServer:close()
    for _, clientState in ipairs(self.clients) do
        clientState.socket:close()
    end
    self.clients = {}
    if self.listener then
        self.listener:close()
        self.listener = nil
    end
end

return HttpServer
