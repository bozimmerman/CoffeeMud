package com.planet_ink.coffee_mud.Locales;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.interfaces.ItemPossessor.Expire;
import com.planet_ink.coffee_mud.core.interfaces.ItemPossessor.Move;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import java.util.*;
/*
   Copyright 2026-2026 Bo Zimmerman

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

	   http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
*/

public class TransferRoom extends ThinRoom implements ForeignObject
{
	protected volatile String	targetHost	= "";
	protected volatile int		targetPort	= 0;

	@Override
	public String ID()
	{
		return "TransferRoom";
	}

	@Override
	public String Name()
	{
		if(targetHost.length()==0)
			return "";
		return targetHost + ":" + targetPort;
	}

	@Override
	public String displayText()
	{
		return Name();
	}

	@Override
	public void send(final MOB source, final CMMsg msg)
	{
		if(msg == null)
			return;
		final List<Runnable> trails = msg.trailerRunnables();
		if((trails != null) && (trails.size() > 0))
		{
			for(final Runnable r : trails)
				CMLib.threads().executeRunnable(r);
		}
	}

	protected boolean requestTransfer(final MOB mob)
	{
		if(!canTransfer(mob))
			return false;
		return CMLib.protocol().sendMPCPForeignTransfer(mob, this, mob.location(), targetHost, targetPort);
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		if((msg.sourceMinor()==CMMsg.TYP_ENTER)
		&&(msg.target()==this)
		&&(msg.source() instanceof MOB))
		{
			final MOB mob = msg.source();
			Log.debugOut("MPCP/Foreign", "ok "+mob.Name()+" can="+canTransfer(mob)+" player="+mob.isPlayer());
			if(!canTransfer(mob))
				return false;
			CMLib.protocol().sendMPCPForeignTransfer(mob, this, mob.location(), targetHost, targetPort);
		}
		return super.okMessage(myHost, msg);
	}

	protected boolean canTransfer(final MOB mob)
	{
		if(mob == null)
			return false;
		if((targetHost.length()==0) || (targetPort <= 0))
		{
			Log.errOut("TransferRoom", "Room '" + roomID() + "' has no target mud configured.");
			return false;
		}
		if(!mob.isPlayer())
			return true;
		final Session S = mob.session();
		if((S == null) || (!S.getClientTelnetMode(Session.TELNET_MPCP)))
		{
			if(S!=null)
				S.println(L("You feel " + Name() + " resist you; you must be connected through the proxy to pass."));
			return false;
		}
		return true;
	}

	@Override
	public void bringMobHere(final MOB mob, final boolean andFollowers)
	{
		Log.debugOut("MPCP/Foreign", "bringMobHere '" + ((mob==null)?"null":mob.Name()) + "' into " + roomID());
		if((mob != null) && (mob.isPlayer()))
		{
			final Room from = mob.location();
			mob.setLocation(this);
			if(canTransfer(mob))
				CMLib.protocol().sendMPCPForeignTransfer(mob, this, from, targetHost, targetPort);
			return;
		}
		if(!requestTransfer(mob))
			super.bringMobHere(mob, andFollowers);
	}

	@Override
	public void addInhabitant(final MOB mob)
	{
		Log.debugOut("MPCP/Foreign", "addInhabitant '" + ((mob==null)?"null":mob.Name()) + "' into " + roomID());
		if(mob != null)
		{
			Log.debugOut("MPCP/Foreign", "  mob '" + mob.Name() + "' entering doorway " + roomID() 
					+ " startRoom=" + ((mob.getStartRoom()==null)?"null":mob.getStartRoom().roomID()) 
					+ " loc=" + ((mob.location()==null)?"null":mob.location().roomID()) 
					+ " sess=" + ((mob.session()==null)?"null":mob.session().getAddress()));
		}
		if((mob != null) && (mob.isPlayer()))
			return;
		if(requestTransfer(mob))
			return;
		if((mob != null) && (mob.getStartRoom() != null) && (mob.getStartRoom() != this))
			mob.getStartRoom().bringMobHere(mob, false);
	}

	@Override
	public void moveItemTo(final Item item)
	{
		moveItemTo(item, Expire.Never);
	}

	@Override
	public void moveItemTo(final Item item, final Expire expire, final Move... moveFlags)
	{
		Log.debugOut("MPCP/Foreign", "moveItemTo '" + ((item==null)?"null":item.Name()) + "' into " + roomID());
		if(item == null)
			return;
		final ItemPossessor owner;
		synchronized(item)
		{
			owner = item.owner();
		}
		if(owner instanceof MOB)
			requestTransfer((MOB)owner);
		else
			CMLib.protocol().sendMPCPForeignTransfer(item, this, null, targetHost, targetPort);
	}

	@Override
	public void addItem(final Item item, final Expire expire)
	{
		Log.debugOut("MPCP/Foreign", "addItem '" + ((item==null)?"null":item.Name()) + "' into " + roomID());
		if(item != null)
			CMLib.protocol().sendMPCPForeignTransfer(item, this, null, targetHost, targetPort);
	}

	@Override
	public void addItem(final Item item)
	{
		addItem(item, Expire.Never);
	}

	@Override
	public String getHost()
	{
		return this.targetHost;
	}

	@Override
	public int getPort()
	{
		return this.targetPort;
	}

	@Override
	public void setForeignHost(String host, int port)
	{
		this.targetHost = host;
		this.targetPort = port;
	}
}
