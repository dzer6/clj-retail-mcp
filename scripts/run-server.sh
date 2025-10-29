#!/bin/bash

# Script to run the Retail MCP Server (stdio transport)

set -e

echo "Starting Retail MCP Server (stdio mode)..."
echo "Make sure RETAIL_API_KEY environment variable is set"
echo ""

if [ -z "$RETAIL_API_KEY" ]; then
    echo "⚠️  WARNING: RETAIL_API_KEY environment variable is not set"
    echo "   Some functionality may not work properly"
    echo ""
fi

# Run the server with stdio transport
cd "$(dirname "$0")/.."
exec clojure -M -m retail.mcp-server.core
